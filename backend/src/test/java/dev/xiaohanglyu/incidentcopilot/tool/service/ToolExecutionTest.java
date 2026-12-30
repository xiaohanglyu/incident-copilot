package dev.xiaohanglyu.incidentcopilot.tool.service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.tool.config.ToolExecutionProperties;
import dev.xiaohanglyu.incidentcopilot.tool.config.ToolProperties;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.InvestigationScope;
import dev.xiaohanglyu.incidentcopilot.tool.domain.RiskLevel;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolSource;
import dev.xiaohanglyu.incidentcopilot.tool.repository.ToolExecutions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.dao.DataAccessResourceFailureException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.longThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ToolExecutionTest {
    @EnableConfigurationProperties(ToolExecutionProperties.class)
    static class Settings {}

    private final ApplicationContextRunner settings = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer()).withUserConfiguration(Settings.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final JsonNode REQUEST = JSON.readTree("{\"toolName\":\"probe\",\"arguments\":{}}");
    private final UUID actor = UUID.randomUUID();
    private final UUID request = UUID.randomUUID();
    private final UUID id = UUID.randomUUID();
    private final InvestigationScope scope = new InvestigationScope(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    private final ToolExecutions executions = mock(ToolExecutions.class);
    private final ToolAccess access = mock(ToolAccess.class);
    record EmptyInput() {}
    private final CopilotTool<EmptyInput, String> probe = mock();
    private final ToolExecutionProperties defaults = new ToolExecutionProperties(Duration.ofSeconds(5), 32768);

    private ToolExecution service(ToolExecutionProperties limits, RiskLevel risk, boolean available) {
        when(probe.inputType()).thenReturn(EmptyInput.class);
        when(probe.definition()).thenReturn(new CopilotToolDefinition("probe", "Test", ToolSource.BUILT_IN,
                risk, CopilotToolDefinition.GENERAL, available));
        var registry = new ToolRegistry(List.of(probe), new ToolProperties(List.of()), new ToolSchemas());
        when(executions.start(request, actor, scope, "probe")).thenReturn(id);
        when(executions.finish(eq(id), anyLong(), any())).thenReturn(true);
        return new ToolExecution(access, registry, executions, new ToolDispatcher(JSON, limits,
                new ToolInputMapper(mock(jakarta.validation.Validator.class))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0s", "-1s", "invalid"})
    void preventsStartupForInvalidTimeout(String timeout) {
        settings.withPropertyValues("TOOL_EXECUTION_TIMEOUT=" + timeout).run(context -> assertThat(context).hasFailed());
    }

    @Test
    void defaultsToFiveSecondsAnd32KiB() {
        settings.run(context -> assertThat(context.getBean(ToolExecutionProperties.class)).isEqualTo(defaults));
    }

    @Test
    void acceptsSixSecondCallWithTenSecondOverride() {
        settings.withPropertyValues("TOOL_EXECUTION_TIMEOUT=10s").run(context -> {
            var limits = context.getBean(ToolExecutionProperties.class);
            assertThat(limits.timeout()).isEqualTo(Duration.ofSeconds(10));
            var service = service(limits, RiskLevel.READ_ONLY, true);
            when(probe.execute(any(), any())).thenAnswer(call -> {
                Thread.sleep(6000);
                return "done";
            });
            assertThat(service.execute(request, actor, scope, REQUEST).data().asString()).isEqualTo("done");
        });
    }

    @Test
    void enforcesEncodedByteLimitIncludingJsonQuotes() {
        var service = service(new ToolExecutionProperties(Duration.ofSeconds(5), 4), RiskLevel.READ_ONLY, true);
        when(probe.execute(any(), any())).thenReturn("é", "é!");

        assertThat(service.execute(request, actor, scope, REQUEST).data().asString()).isEqualTo("é");
        assertFailure(service, REQUEST, "RESULT_TOO_LARGE");
    }

    @Test
    void rejectsWriteRiskUnavailableToolAndOverridesBeforeDispatch() {
        assertFailure(service(defaults, RiskLevel.WRITE, true), REQUEST, "ACCESS_DENIED");
        assertFailure(service(defaults, RiskLevel.READ_ONLY, false), REQUEST, "TOOL_UNAVAILABLE");
        assertFailure(service(defaults, RiskLevel.READ_ONLY, true),
                JSON.readTree("{\"toolName\":\"probe\",\"arguments\":{\"projectId\":\"other\"}}"), "INVALID_ARGUMENTS");
        verify(probe, never()).execute(any(), any());
    }

    @Test
    void failsClosedWhenEitherWriteFails() {
        var service = service(defaults, RiskLevel.READ_ONLY, true);
        when(executions.start(request, actor, scope, "probe"))
                .thenThrow(new DataAccessResourceFailureException("secret")).thenReturn(id);
        assertFailure(service, REQUEST, "EXECUTION_STORAGE_UNAVAILABLE");
        verify(probe, never()).execute(any(), any());

        when(probe.execute(any(), any())).thenReturn("secret");
        when(executions.finish(eq(id), anyLong(), isNull())).thenReturn(false);
        assertFailure(service, REQUEST, "EXECUTION_STORAGE_UNAVAILABLE");
    }

    @Test
    void hidesHandlerDetails() {
        var service = service(defaults, RiskLevel.READ_ONLY, true);
        when(probe.execute(any(), any())).thenThrow(new IllegalStateException("secret"));
        assertFailure(service, REQUEST, "EXECUTION_FAILED");
        verify(executions).finish(eq(id), anyLong(), eq("EXECUTION_FAILED"));
    }

    @Test
    void shortensTheTimeoutToTheTimeTheCallerHasLeft() {
        var service = service(defaults, RiskLevel.READ_ONLY, true);
        when(probe.execute(any(), any())).thenAnswer(call -> {
            Thread.sleep(3000);
            return "late";
        });

        assertThatThrownBy(() -> service.execute(request, actor, scope, REQUEST, Duration.ofMillis(100)))
                .isInstanceOfSatisfying(ApiException.class,
                        failure -> assertThat(failure.code()).isEqualTo("EXECUTION_TIMEOUT"));
        verify(executions).finish(eq(id), longThat(duration -> duration < 3000), eq("EXECUTION_TIMEOUT"));
    }

    @Test
    void savesTheOutcomeOfAnInterruptedCallWithoutTheInterruptAndThenRestoresIt() {
        var service = service(defaults, RiskLevel.READ_ONLY, true);
        when(probe.execute(any(), any())).thenReturn("unread");
        when(executions.finish(eq(id), anyLong(), any())).thenAnswer(call -> {
            assertThat(Thread.currentThread().isInterrupted()).isFalse();
            return true;
        });

        Thread.currentThread().interrupt();
        try {
            assertFailure(service, REQUEST, "EXECUTION_FAILED");
        } finally {
            assertThat(Thread.interrupted()).as("the interrupt is restored").isTrue();
        }
        verify(executions).finish(eq(id), anyLong(), eq("EXECUTION_FAILED"));
    }

    @Test
    void listsOnlyAvailableReadOnlyToolsTheActorMayRunWhateverTheirSource() {
        assertThat(service(defaults, RiskLevel.READ_ONLY, true).listAuthorizedTools(actor, scope)).isEmpty();

        when(access.hasPermissions(any(), any())).thenReturn(true);
        assertThat(service(defaults, RiskLevel.READ_ONLY, true).listAuthorizedTools(actor, scope))
                .extracting(registration -> registration.definition().name()).containsExactly("probe");
        assertThat(service(defaults, RiskLevel.WRITE, true).listAuthorizedTools(actor, scope)).isEmpty();
        assertThat(service(defaults, RiskLevel.READ_ONLY, false).listAuthorizedTools(actor, scope)).isEmpty();
    }

    private void assertFailure(ToolExecution service, JsonNode body, String code) {
        assertThatThrownBy(() -> service.execute(request, actor, scope, body))
                .isInstanceOfSatisfying(ApiException.class, failure -> {
                    assertThat(failure.code()).isEqualTo(code);
                    assertThat(failure.getMessage()).doesNotContain("secret");
                });
    }
}
