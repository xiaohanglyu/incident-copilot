package dev.xiaohanglyu.incidentcopilot.model.service;

import java.util.List;
import java.util.Set;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.model.client.ProviderAnswer;
import dev.xiaohanglyu.incidentcopilot.model.client.ProviderModelLists;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties.Model;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties.Provider;
import dev.xiaohanglyu.incidentcopilot.model.domain.ConnectionOutcome;
import dev.xiaohanglyu.incidentcopilot.model.dto.ConnectionTestResult;
import dev.xiaohanglyu.incidentcopilot.model.dto.ConnectionTestResult.ModelListing;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProviderConnectionTestsTest {

    private final ModelRegistry registry = new ModelRegistry(new ModelProperties(List.of(
            new Provider("local", "Local", "OPENAI_COMPATIBLE", "http://localhost:8080/v1", null, true, List.of(
                    new Model("local-b", "b.gguf", "B", 8192, 1024, "t", false),
                    new Model("local-a", "a.gguf", "A", 8192, 1024, "t", true))),
            new Provider("off", "Off", "OPENAI_COMPATIBLE", "http://localhost:8081/v1", null, false, List.of()),
            new Provider("keyless", "Missing key", "OPENAI_COMPATIBLE", "https://k.example.com/v1", "", true, List.of()),
            new Provider("other", "Other", "ANOTHER_PROTOCOL", "https://o.example.com/v1", null, true, List.of()))));
    private final ProviderModelLists modelLists = mock(ProviderModelLists.class);
    private final ProviderConnectionTests tests = new ProviderConnectionTests(registry, modelLists);

    @Test
    void marksEachConfiguredModelListedOrNotWhenConnected() {
        when(modelLists.isSupported(registry.findProvider("local").orElseThrow())).thenReturn(true);
        when(modelLists.fetch("local")).thenReturn(new ProviderAnswer(ConnectionOutcome.CONNECTED, Set.of("a.gguf"), null));

        ConnectionTestResult connectionTestResult = tests.test("local");

        assertThat(connectionTestResult.providerId()).isEqualTo("local");
        assertThat(connectionTestResult.outcome()).isEqualTo(ConnectionOutcome.CONNECTED);
        assertThat(connectionTestResult.checkedAt()).isNotNull();
        assertThat(connectionTestResult.durationMs()).isNotNegative();
        assertThat(connectionTestResult.models())
                .containsExactly(new ModelListing("local-a", true), new ModelListing("local-b", false));
    }

    @Test
    void leavesListingUnknownWhenTheProviderDidNotAnswer() {
        when(modelLists.isSupported(registry.findProvider("local").orElseThrow())).thenReturn(true);
        when(modelLists.fetch("local")).thenReturn(new ProviderAnswer(ConnectionOutcome.TIMEOUT, Set.of(), "deadline"));

        ConnectionTestResult connectionTestResult = tests.test("local");

        assertThat(connectionTestResult.outcome()).isEqualTo(ConnectionOutcome.TIMEOUT);
        assertThat(connectionTestResult.models())
                .containsExactly(new ModelListing("local-a", null), new ModelListing("local-b", null));
    }

    @Test
    void refusesUnknownUnavailableAndUnsupportedProvidersWithoutContactingThem() {
        assertError(() -> tests.test("unknown"), "MODEL_PROVIDER_NOT_FOUND");
        assertError(() -> tests.test("off"), "MODEL_PROVIDER_UNAVAILABLE");
        assertError(() -> tests.test("keyless"), "MODEL_PROVIDER_UNAVAILABLE");
        assertError(() -> tests.test("other"), "CONNECTION_TEST_NOT_SUPPORTED");
        verify(modelLists, never()).fetch(anyString());
    }

    private static void assertError(Runnable call, String code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ApiException.class,
                exception -> assertThat(exception.code()).isEqualTo(code));
    }
}
