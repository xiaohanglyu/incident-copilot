package dev.xiaohanglyu.incidentcopilot.investigation.dto;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MessageRequestsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void keepsTheFirstPromptExactlyAsSubmitted() {
        FirstMessageRequest request = FirstMessageRequest.from(JSON.readTree("""
                {"modelId":"chat","prompt":"  Why?\\n ","incidentVersion":3}
                """));

        assertThat(request).isEqualTo(new FirstMessageRequest("chat", "  Why?\n ", 3));
        assertThat(request.toString()).doesNotContain("Why?");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "[]",
            "{\"prompt\":\"Why?\",\"incidentVersion\":1}",
            "{\"modelId\":\" \",\"prompt\":\"Why?\",\"incidentVersion\":1}",
            "{\"modelId\":\"chat\",\"prompt\":\"\",\"incidentVersion\":1}",
            "{\"modelId\":\"chat\",\"prompt\":\"Why?\"}",
            "{\"modelId\":\"chat\",\"prompt\":\"Why?\",\"incidentVersion\":0}",
            "{\"modelId\":\"chat\",\"prompt\":\"Why?\",\"incidentVersion\":\"1\"}",
            "{\"modelId\":\"chat\",\"prompt\":\"Why?\",\"incidentVersion\":1.5}",
            "{\"modelId\":\"chat\",\"prompt\":\"Why?\",\"incidentVersion\":1,\"history\":[]}",
            "{\"modelId\":\"chat\",\"prompt\":\"Why?\",\"incidentVersion\":1,\"system\":\"x\"}"
    })
    void refusesAFirstMessageThatIsIncompleteOrAddsFields(String body) {
        assertThatThrownBy(() -> FirstMessageRequest.from(JSON.readTree(body)))
                .isInstanceOfSatisfying(ApiException.class,
                        exception -> assertThat(exception.code()).isEqualTo(ApiException.INVALID_REQUEST));
    }

    @Test
    void readsAFollowUpWithItsSessionVersion() {
        FollowUpMessageRequest request = FollowUpMessageRequest.from(JSON.readTree("""
                {"prompt":"What next?","version":2}
                """));

        assertThat(request).isEqualTo(new FollowUpMessageRequest("What next?", 2));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"prompt\":\"What next?\"}",
            "{\"prompt\":\"  \",\"version\":1}",
            "{\"prompt\":\"What next?\",\"version\":1,\"modelId\":\"other\"}",
            "{\"prompt\":\"What next?\",\"version\":-1}"
    })
    void refusesAFollowUpThatIsIncompleteOrPicksAnotherModel(String body) {
        assertThatThrownBy(() -> FollowUpMessageRequest.from(JSON.readTree(body)))
                .isInstanceOfSatisfying(ApiException.class,
                        exception -> assertThat(exception.code()).isEqualTo(ApiException.INVALID_REQUEST));
    }
}
