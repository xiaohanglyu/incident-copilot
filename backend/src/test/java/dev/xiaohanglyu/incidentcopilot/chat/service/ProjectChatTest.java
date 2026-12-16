package dev.xiaohanglyu.incidentcopilot.chat.service;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.exception.AccessErrors;
import dev.xiaohanglyu.incidentcopilot.access.service.ProjectAdministration;
import dev.xiaohanglyu.incidentcopilot.chat.dto.ChatModelView;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.model.client.ProviderChatModels;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelInvocationProperties;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties.Model;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties.Provider;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelCall;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelInvoker;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelRegistry;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProjectChatTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final UUID PROJECT = UUID.randomUUID();
    private static final UUID USER = UUID.randomUUID();

    private final ModelProperties properties = new ModelProperties(List.of(
            new Provider("primary", "Primary", "OPENAI_COMPATIBLE", "https://primary.example.com/v1", "sk-synthetic",
                    true, List.of(model("primary-zeta", true), model("primary-alpha", true), model("primary-off", false))),
            new Provider("missing", "Missing key", "OPENAI_COMPATIBLE", "https://missing.example.com/v1", "", true,
                    List.of(model("missing-chat", true))),
            new Provider("off", "Off", "OPENAI_COMPATIBLE", "http://off.example.com/v1", null, false,
                    List.of(model("off-chat", true))),
            new Provider("other", "Other", "ANOTHER_PROTOCOL", "https://other.example.com/v1", null, true,
                    List.of(model("other-chat", true)))));
    private final ModelInvocationProperties invocation = new ModelInvocationProperties(Duration.ofSeconds(5));
    private final ProjectAdministration projectAdministration = mock(ProjectAdministration.class);
    private final ProjectChat projectChat = new ProjectChat(projectAdministration, new ModelRegistry(properties),
            new ModelInvoker(new ProviderChatModels(properties, invocation), invocation));

    @Test
    void listsOnlyCallableModelsByIdBeforePaging() {
        assertThat(projectChat.listModels(PROJECT, Map.of()).content()).containsExactly(
                new ChatModelView("primary-alpha", "primary-alpha display"),
                new ChatModelView("primary-zeta", "primary-zeta display"));

        assertThat(projectChat.listModels(PROJECT, Map.of("page", "1", "size", "1")).content())
                .extracting(ChatModelView::id).containsExactly("primary-zeta");
        assertThat(projectChat.listModels(PROJECT, Map.of("size", "1")).totalElements()).isEqualTo(2);
    }

    @Test
    void refusesFiltersAndBadPages() {
        for (Map<String, String> parameters : List.of(Map.of("providerId", "primary"), Map.of("size", "101"),
                Map.of("page", "-1"))) {
            assertCode(() -> projectChat.listModels(PROJECT, parameters), ApiException.INVALID_REQUEST);
        }
    }

    @Test
    void preparesACallForTheProjectAndUserFromTheServer() {
        ModelCall call = projectChat.prepareCall(PROJECT, USER, JSON.readTree(
                "{\"modelId\":\"primary-zeta\",\"prompt\":\"Hello\\nthere\"}"));

        assertThat(call.model().id()).isEqualTo("primary-zeta");
        assertThat(call.model().name()).isEqualTo("primary-zeta-name");
        assertThat(call.prompt()).isEqualTo("Hello\nthere");
        assertThat(call.projectId()).isEqualTo(PROJECT);
        assertThat(call.userId()).isEqualTo(USER);
        assertThat(call.toString()).doesNotContain("Hello");
    }

    @Test
    void refusesAnUnknownModelAndNeverSubstitutesAnother() {
        assertCode(() -> prepare("primary-gone"), "MODEL_NOT_FOUND");
    }

    @Test
    void refusesModelsThatCannotBeCalledNow() {
        for (String modelId : List.of("primary-off", "missing-chat", "off-chat", "other-chat")) {
            assertCode(() -> prepare(modelId), "MODEL_UNAVAILABLE");
        }
    }

    @Test
    void checksTheRequestBeforeTheModel() {
        assertCode(() -> projectChat.prepareCall(PROJECT, USER, JSON.readTree("{\"modelId\":\"primary-gone\"}")),
                ApiException.INVALID_REQUEST);
    }

    @Test
    void answersAnUnknownProjectBeforeAnythingElse() {
        UUID unknown = UUID.randomUUID();
        when(projectAdministration.find(unknown)).thenThrow(AccessErrors.projectNotFound());

        assertCode(() -> projectChat.listModels(unknown, Map.of("size", "500")), "PROJECT_NOT_FOUND");
        assertCode(() -> projectChat.prepareCall(unknown, USER, JSON.readTree("{}")), "PROJECT_NOT_FOUND");
    }

    private ModelCall prepare(String modelId) {
        return projectChat.prepareCall(PROJECT, USER, JSON.readTree(
                "{\"modelId\":\"" + modelId + "\",\"prompt\":\"Hello\"}"));
    }

    private static Model model(String id, boolean enabled) {
        return new Model(id, id + "-name", id + " display", 8192, 512, "t", enabled);
    }

    private static void assertCode(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class,
                exception -> assertThat(exception.code()).isEqualTo(code));
    }
}
