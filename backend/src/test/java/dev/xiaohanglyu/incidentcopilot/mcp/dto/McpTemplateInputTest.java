package dev.xiaohanglyu.incidentcopilot.mcp.dto;

import java.util.stream.Collectors;
import java.util.stream.IntStream;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpAuthenticationType;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpHeaderDefinition;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What a template request may say, and how it is normalized.
 */
class McpTemplateInputTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void readsACompleteTemplateAndTrimsItsText() {
        McpTemplateInput input = McpTemplateInput.parseNewTemplate(readJson("""
                {"name": "  Grafana ", "description": " Dashboards ", "defaultUrl": " https://mcp.example.com/v1?team=sre ",
                 "authenticationType": "API_KEY",
                 "headers": [{"name": " X-Org ", "defaultValue": " main ", "isSecret": false},
                             {"name": "X-Token", "defaultValue": null, "isSecret": true}]}
                """));

        assertThat(input.name()).isEqualTo("Grafana");
        assertThat(input.description()).isEqualTo("Dashboards");
        assertThat(input.defaultUrl()).isEqualTo("https://mcp.example.com/v1?team=sre");
        assertThat(input.authenticationType()).isEqualTo(McpAuthenticationType.API_KEY);
        assertThat(input.headers()).containsExactly(new McpHeaderDefinition("X-Org", "main", false),
                new McpHeaderDefinition("X-Token", null, true));
    }

    @Test
    void treatsAbsentNullAndBlankOptionalFieldsAsNone() {
        for (String optionalFields : new String[] { "",
                ", \"description\": null, \"defaultUrl\": null, \"headers\": null",
                ", \"description\": \" \", \"defaultUrl\": \"\", \"headers\": []" }) {
            McpTemplateInput input = McpTemplateInput.parseNewTemplate(
                    readJson("{\"name\": \"Grafana\", \"authenticationType\": \"NONE\"" + optionalFields + "}"));

            assertThat(input.description()).isNull();
            assertThat(input.defaultUrl()).isNull();
            assertThat(input.headers()).isEmpty();
        }
    }

    @ParameterizedTest
    @EnumSource(McpAuthenticationType.class)
    void acceptsEveryAuthenticationType(McpAuthenticationType type) {
        assertThat(parseWith("authenticationType", "\"" + type + "\"")
                .authenticationType()).isEqualTo(type);
    }

    @ParameterizedTest
    @ValueSource(strings = { "null", "\"\"", "\"bearer_token\"", "\"OAUTH\"", "1" })
    void rejectsAnUnknownAuthenticationType(String value) {
        assertRejected(() -> parseWith("authenticationType", value),
                "authenticationType");
    }

    @ParameterizedTest
    @ValueSource(strings = { "null", "\"  \"", "7", "\"two\\nlines\"" })
    void rejectsAnInvalidName(String value) {
        assertRejected(() -> parseWith("name", value), "name");
    }

    @Test
    void limitsTheLengthOfText() {
        String longestName = "n".repeat(McpTemplateInput.MAX_NAME_LENGTH);
        String longestDescription = "d".repeat(McpTemplateInput.MAX_DESCRIPTION_LENGTH);

        assertThat(parseWith("name", quote(longestName)).name()).isEqualTo(longestName);
        assertThat(parseWith("description", quote(longestDescription)).description())
                .isEqualTo(longestDescription);
        assertRejected(() -> parseWith("name", quote(longestName + "n")), "at most");
        assertRejected(() -> parseWith("description", quote(longestDescription + "d")),
                "at most");
    }

    @ParameterizedTest
    @ValueSource(strings = { "https://api.githubcopilot.com/mcp/readonly", "http://localhost:8080/mcp",
            "http://127.0.0.1/mcp" })
    void acceptsASecureOrLocalUrl(String url) {
        assertThat(parseWith("defaultUrl", quote(url)).defaultUrl()).isEqualTo(url);
    }

    @ParameterizedTest
    @ValueSource(strings = { "http://mcp.example.com", "mcp.example.com/v1", "ftp://mcp.example.com", "https://",
            "https://user:password@mcp.example.com", "https://mcp.example.com/#tools", "https://mcp example.com" })
    void rejectsAnUnusableUrlWithoutRepeatingIt(String url) {
        assertThatThrownBy(() -> parseWith("defaultUrl", quote(url)))
                .isInstanceOf(ApiException.class)
                .hasMessageStartingWith("defaultUrl")
                .hasMessageNotContaining("password");
    }

    @Test
    void rejectsAUrlThatIsTooLong() {
        String url = "https://mcp.example.com/" + "p".repeat(McpTemplateInput.MAX_URL_LENGTH);

        assertRejected(() -> parseWith("defaultUrl", quote(url)), "at most");
    }

    @Test
    void rejectsDuplicateHeaderNamesWhateverTheirCase() {
        assertRejected(() -> parseWithHeaders("[{\"name\": \"X-Org\"}, {\"name\": \"x-oRG\"}]"), "more than once");
    }

    @ParameterizedTest
    @ValueSource(strings = { "Authorization", "proxy-authorization", "ACCEPT", "Content-Type", "Host",
            "Mcp-Session-Id", "MCP-Protocol-Version", "Last-Event-ID" })
    void rejectsHeadersThatAuthenticationOrTheProtocolSets(String name) {
        assertRejected(() -> parseWithHeaders("[{\"name\": \"" + name + "\"}]"), "cannot be configured");
    }

    @Test
    void acceptsAVendorHeaderThatOnlyMentionsMcp() {
        assertThat(parseWithHeaders("[{\"name\": \"X-MCP-Toolsets\", \"defaultValue\": \"repos\"}]").headers())
                .containsExactly(new McpHeaderDefinition("X-MCP-Toolsets", "repos", false));
    }

    @Test
    void rejectsADefaultForASecretHeaderWithoutRepeatingIt() {
        assertThatThrownBy(
                () -> parseWithHeaders("[{\"name\": \"X-Key\", \"defaultValue\": \"hunter2\", \"isSecret\": true}]"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("X-Key")
                .hasMessageNotContaining("hunter2");
    }

    @ParameterizedTest
    @ValueSource(strings = { "{}", "[1]", "[{}]", "[{\"name\": \" \"}]", "[{\"name\": \"X Org\"}]",
            "[{\"name\": \"X-Org:\"}]", "[{\"name\": \"X-Org\", \"value\": \"main\"}]",
            "[{\"name\": \"X-Org\", \"isSecret\": \"yes\"}]", "[{\"name\": \"X-Org\", \"isSecret\": null}]",
            "[{\"name\": \"X-Org\", \"defaultValue\": 1}]",
            "[{\"name\": \"X-Org\", \"defaultValue\": \"a\\r\\nHost: evil\"}]",
            "[{\"name\": \"X-Org\", \"defaultValue\": \"é\"}]" })
    void rejectsMalformedHeaders(String headers) {
        assertRejected(() -> parseWithHeaders(headers), "");
    }

    @Test
    void limitsTheNumberOfHeaders() {
        assertThat(parseWithHeaders(buildHeaders(McpTemplateInput.MAX_HEADERS)).headers())
                .hasSize(McpTemplateInput.MAX_HEADERS);
        assertRejected(() -> parseWithHeaders(buildHeaders(McpTemplateInput.MAX_HEADERS + 1)), "at most");
    }

    @Test
    void readsAnEditWithTheVersionItReplaces() {
        McpTemplateInput.Edit edit = McpTemplateInput.parseEdit(
                readJson("{\"versionNumber\": 3, \"name\": \"Grafana\", \"authenticationType\": \"BASIC\"}"));

        assertThat(edit.expectedVersionNumber()).isEqualTo(3);
        assertThat(edit.input().name()).isEqualTo("Grafana");
    }

    @ParameterizedTest
    @ValueSource(strings = { "null", "0", "1.5", "\"1\"", "99999999999999999999" })
    void rejectsAnEditWithoutAUsableVersion(String versionNumber) {
        assertRejected(() -> McpTemplateInput.parseEdit(readJson("{\"versionNumber\": " + versionNumber
                + ", \"name\": \"Grafana\", \"authenticationType\": \"NONE\"}")), "versionNumber");
    }

    @Test
    void rejectsFieldsTheRequestDoesNotAccept() {
        assertRejected(() -> parseWith("versionNumber", "1"), "versionNumber");
        assertRejected(() -> parseWith("transport", "\"STDIO\""), "transport");
        assertRejected(() -> McpTemplateInput.isEnabled(readJson("{\"enabled\": true, \"name\": \"Grafana\"}")), "name");
    }

    @ParameterizedTest
    @ValueSource(strings = { "null", "[]", "\"text\"" })
    void rejectsABodyThatIsNotAnObject(String body) {
        assertRejected(() -> McpTemplateInput.parseNewTemplate(readJson(body)), "JSON object");
    }

    @Test
    void readsWhetherToEnable() {
        assertThat(McpTemplateInput.isEnabled(readJson("{\"enabled\": true}"))).isTrue();
        assertThat(McpTemplateInput.isEnabled(readJson("{\"enabled\": false}"))).isFalse();
        assertRejected(() -> McpTemplateInput.isEnabled(readJson("{}")), "enabled");
        assertRejected(() -> McpTemplateInput.isEnabled(readJson("{\"enabled\": \"true\"}")), "enabled");
    }

    // Parses a valid template with one field set to this JSON value.
    private static McpTemplateInput parseWith(String field, String value) {
        var body = JSON.createObjectNode().put("name", "Grafana").put("authenticationType", "NONE");
        return McpTemplateInput.parseNewTemplate(body.set(field, readJson(value)));
    }

    private static McpTemplateInput parseWithHeaders(String headers) {
        return parseWith("headers", headers);
    }

    private static String buildHeaders(int count) {
        return IntStream.range(0, count).mapToObj(index -> "{\"name\": \"X-" + index + "\"}")
                .collect(Collectors.joining(",", "[", "]"));
    }

    private static String quote(String text) {
        return JSON.writeValueAsString(text);
    }

    private static JsonNode readJson(String text) {
        return JSON.readTree(text);
    }

    private static void assertRejected(ThrowingCallable call, String message) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(ApiException.class,
                        exception -> assertThat(exception.code()).isEqualTo(ApiException.INVALID_REQUEST))
                .hasMessageContaining(message);
    }
}
