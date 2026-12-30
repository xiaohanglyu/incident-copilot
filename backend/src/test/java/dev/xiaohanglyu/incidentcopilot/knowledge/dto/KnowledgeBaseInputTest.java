package dev.xiaohanglyu.incidentcopilot.knowledge.dto;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.KnowledgeBaseInput.NewKnowledgeBase;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.KnowledgeBaseInput.SettingsChange;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KnowledgeBaseInputTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void turnsAiRetrievalOnAndLeavesTheDescriptionOutByDefault() {
        assertThat(KnowledgeBaseInput.newKnowledgeBase(json("{\"name\":\" Operations \",\"description\":\"  \"}")))
                .isEqualTo(new NewKnowledgeBase("Operations", null, true));
    }

    @Test
    void readsEverySettingOfANewBase() {
        assertThat(KnowledgeBaseInput.newKnowledgeBase(
                json("{\"name\":\"Operations\",\"description\":\" Runbooks \",\"enabled\":false}")))
                .isEqualTo(new NewKnowledgeBase("Operations", "Runbooks", false));
    }

    @Test
    void acceptsANameAndDescriptionAtTheirLimitsAndRejectsLongerOnes() {
        String name = "n".repeat(100);
        String description = "d".repeat(2_000);

        assertThat(KnowledgeBaseInput.newKnowledgeBase(baseOf(name, description)))
                .isEqualTo(new NewKnowledgeBase(name, description, true));
        assertInvalid(() -> KnowledgeBaseInput.newKnowledgeBase(baseOf(name + "n", description)));
        assertInvalid(() -> KnowledgeBaseInput.newKnowledgeBase(baseOf(name, description + "d")));
    }

    @ParameterizedTest
    @ValueSource(strings = { "[]", "{}", "{\"name\":\"  \"}", "{\"name\":1}", "{\"name\":\"a\\u0000b\"}",
            "{\"name\":\"n\",\"description\":1}", "{\"name\":\"n\",\"enabled\":null}",
            "{\"name\":\"n\",\"enabled\":\"true\"}", "{\"name\":\"n\",\"revision\":1}" })
    void rejectsAnInvalidNewBase(String body) {
        assertInvalid(() -> KnowledgeBaseInput.newKnowledgeBase(json(body)));
    }

    @Test
    void tellsAnOmittedSettingFromAClearedDescription() {
        assertThat(KnowledgeBaseInput.settingsChange(json("{\"revision\":3,\"enabled\":false}")))
                .isEqualTo(new SettingsChange(3, null, false, null, false));
        assertThat(KnowledgeBaseInput.settingsChange(json("{\"revision\":3,\"description\":null}")))
                .isEqualTo(new SettingsChange(3, null, true, null, null));
        assertThat(KnowledgeBaseInput.settingsChange(json("{\"revision\":3,\"name\":\"Runbooks\"}")))
                .isEqualTo(new SettingsChange(3, "Runbooks", false, null, null));
    }

    @ParameterizedTest
    @ValueSource(strings = { "{\"revision\":1}", "{\"name\":\"n\"}", "{\"revision\":0,\"name\":\"n\"}",
            "{\"revision\":1.5,\"name\":\"n\"}", "{\"revision\":\"1\",\"name\":\"n\"}",
            "{\"revision\":1,\"name\":null}", "{\"revision\":1,\"projectId\":\"p\"}" })
    void rejectsAnInvalidSettingsChange(String body) {
        assertInvalid(() -> KnowledgeBaseInput.settingsChange(json(body)));
    }

    private static JsonNode baseOf(String name, String description) {
        return JSON.createObjectNode().put("name", name).put("description", description);
    }

    private static JsonNode json(String body) {
        return JSON.readTree(body);
    }

    private static void assertInvalid(Runnable read) {
        assertThatThrownBy(read::run).isInstanceOfSatisfying(ApiException.class,
                exception -> assertThat(exception.code()).isEqualTo("INVALID_REQUEST"));
    }
}
