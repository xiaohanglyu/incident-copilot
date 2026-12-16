package dev.xiaohanglyu.incidentcopilot.chat.dto;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChatMessageRequestTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void keepsThePromptExactlyAsSubmitted() {
        ChatMessageRequest request = ChatMessageRequest.from(
                json("{\"modelId\":\"primary-chat\",\"prompt\":\"  Line one\\n\\nLine two  \"}"));

        assertThat(request.modelId()).isEqualTo("primary-chat");
        assertThat(request.prompt()).isEqualTo("  Line one\n\nLine two  ");
    }

    @ParameterizedTest
    @ValueSource(strings = { "[]", "\"prompt\"", "null", "{}", "{\"modelId\":\"m\"}", "{\"prompt\":\"p\"}",
            "{\"modelId\":\"\",\"prompt\":\"p\"}", "{\"modelId\":\" \",\"prompt\":\"p\"}",
            "{\"modelId\":\"m\",\"prompt\":\"\"}", "{\"modelId\":\"m\",\"prompt\":\"\\n\\t \"}",
            "{\"modelId\":null,\"prompt\":\"p\"}", "{\"modelId\":\"m\",\"prompt\":null}",
            "{\"modelId\":7,\"prompt\":\"p\"}", "{\"modelId\":\"m\",\"prompt\":[\"p\"]}",
            "{\"modelId\":\"m\",\"prompt\":{\"text\":\"p\"}}" })
    void rejectsAMissingBlankOrWronglyTypedValue(String body) {
        assertInvalid(json(body));
    }

    @ParameterizedTest
    @ValueSource(strings = { "history", "messages", "system", "tools", "temperature", "baseUrl", "apiKey", "userId",
            "projectId" })
    void rejectsAnyOtherField(String field) {
        assertThatThrownBy(() -> ChatMessageRequest.from(json("{\"modelId\":\"m\",\"prompt\":\"p\",\"" + field
                + "\":\"x\"}")))
                .isInstanceOfSatisfying(ApiException.class, exception -> {
                    assertThat(exception.code()).isEqualTo(ApiException.INVALID_REQUEST);
                    assertThat(exception.getMessage()).isEqualTo("Unknown field: " + field + ".");
                });
    }

    @Test
    void rejectsAMissingBody() {
        assertInvalid(null);
    }

    private static void assertInvalid(JsonNode body) {
        assertThatThrownBy(() -> ChatMessageRequest.from(body))
                .isInstanceOfSatisfying(ApiException.class,
                        exception -> assertThat(exception.code()).isEqualTo(ApiException.INVALID_REQUEST));
    }

    private static JsonNode json(String body) {
        return JSON.readTree(body);
    }
}
