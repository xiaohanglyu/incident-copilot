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

/** What a template request may say, and how it is normalized. */
class McpTemplateInputTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void readsACompleteTemplateAndTrimsItsText() {
        McpTemplateInput input = McpTemplateInput.newTemplate(json("""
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
            McpTemplateInput input = McpTemplateInput.newTemplate(
                    json("{\"name\": \"Grafana\", \"authenticationType\": \"NONE\"" + optionalFields + "}"));

            assertThat(input.description()).isNull();
            assertThat(input.defaultUrl()).isNull();
            assertThat(input.headers()).isEmpty();
        }
    }

    @ParameterizedTest
    @EnumSource(McpAuthenticationType.class)
    void acceptsEveryAuthenticationType(McpAuthenticationType type) {
        assertThat(McpTemplateInput.newTemplate(template("authenticationType", "\"" + type + "\""))
                .authenticationType()).isEqualTo(type);
    }

    @ParameterizedTest
    @ValueSource(strings = { "null", "\"\"", "\"bearer_token\"", "\"OAUTH\"", "1" })
    void rejectsAnUnknownAuthenticationType(String value) {
        assertRejected(() -> McpTemplateInput.newTemplate(template("authenticationType", value)),
                "authenticationType");
    }

    @ParameterizedTest
    @ValueSource(strings = { "null", "\"  \"", "7", "\"two\\nlines\"" })
    void rejectsAnInvalidName(String value) {
        assertRejected(() -> McpTemplateInput.newTemplate(template("name", value)), "name");
    }

    @Test
    void limitsTheLengthOfText() {
        String longestName = "n".repeat(McpTemplateInput.MAX_NAME_LENGTH);
        String longestDescription = "d".repeat(McpTemplateInput.MAX_DESCRIPTION_LENGTH);

        assertThat(McpTemplateInput.newTemplate(template("name", quoted(longestName))).name()).isEqualTo(longestName);
        assertThat(McpTemplateInput.newTemplate(template("description", quoted(longestDescription))).description())
                .isEqualTo(longestDescription);
        assertRejected(() -> McpTemplateInput.newTemplate(template("name", quoted(longestName + "n"))), "at most");
        assertRejected(() -> McpTemplateInput.newTemplate(template("description", quoted(longestDescription + "d"))),
                "at most");
    }

    @ParameterizedTest
    @ValueSource(strings = { "https://api.githubcopilot.com/mcp/readonly", "http://localhost:8080/mcp",
            "http://127.0.0.1/mcp" })
    void acceptsASecureOrLocalUrl(String url) {
        assertThat(McpTemplateInput.newTemplate(template("defaultUrl", quoted(url))).defaultUrl()).isEqualTo(url);
    }

    @ParameterizedTest
    @ValueSource(strings = { "http://mcp.example.com", "mcp.example.com/v1", "ftp://mcp.example.com", "https://",
            "https://user:password@mcp.example.com", "https://mcp.example.com/#tools", "https://mcp example.com" })
    void rejectsAnUnusableUrlWithoutRepeatingIt(String url) {
        assertThatThrownBy(() -> McpTemplateInput.newTemplate(template("defaultUrl", quoted(url))))
                .isInstanceOf(ApiException.class)
                .hasMessageStartingWith("defaultUrl")
                .hasMessageNotContaining("password");
    }

    @Test
    void rejectsAUrlThatIsTooLong() {
        String url = "https://mcp.example.com/" + "p".repeat(McpTemplateInput.MAX_URL_LENGTH);

        assertRejected(() -> McpTemplateInput.newTemplate(template("defaultUrl", quoted(url))), "at most");
    }

    @Test
    void rejectsDuplicateHeaderNamesWhateverTheirCase() {
        assertRejected(() -> withHeaders("[{\"name\": \"X-Org\"}, {\"name\": \"x-oRG\"}]"), "more than once");
    }

    @ParameterizedTest
    @ValueSource(strings = { "Authorization", "proxy-authorization", "ACCEPT", "Content-Type", "Host",
            "Mcp-Session-Id", "MCP-Protocol-Version", "Last-Event-ID" })
    void rejectsHeadersThatAuthenticationOrTheProtocolSets(String name) {
        assertRejected(() -> withHeaders("[{\"name\": \"" + name + "\"}]"), "cannot be configured");
    }

    @Test
    void acceptsAVendorHeaderThatOnlyMentionsMcp() {
        assertThat(withHeaders("[{\"name\": \"X-MCP-Toolsets\", \"defaultValue\": \"repos\"}]").headers())
                .containsExactly(new McpHeaderDefinition("X-MCP-Toolsets", "repos", false));
    }

    @Test
    void rejectsADefaultForASecretHeaderWithoutRepeatingIt() {
        assertThatThrownBy(
                () -> withHeaders("[{\"name\": \"X-Key\", \"defaultValue\": \"hunter2\", \"isSecret\": true}]"))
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
        assertRejected(() -> withHeaders(headers), "");
    }

    @Test
    void limitsTheNumberOfHeaders() {
        assertThat(withHeaders(headers(McpTemplateInput.MAX_HEADERS)).headers())
                .hasSize(McpTemplateInput.MAX_HEADERS);
        assertRejected(() -> withHeaders(headers(McpTemplateInput.MAX_HEADERS + 1)), "at most");
    }

    @Test
    void readsAnEditWithTheVersionItReplaces() {
        McpTemplateInput.Edit edit = McpTemplateInput.edit(
                json("{\"versionNumber\": 3, \"name\": \"Grafana\", \"authenticationType\": \"BASIC\"}"));

        assertThat(edit.expectedVersionNumber()).isEqualTo(3);
        assertThat(edit.input().name()).isEqualTo("Grafana");
    }

    @ParameterizedTest
    @ValueSource(strings = { "null", "0", "1.5", "\"1\"", "99999999999999999999" })
    void rejectsAnEditWithoutAUsableVersion(String versionNumber) {
        assertRejected(() -> McpTemplateInput.edit(json("{\"versionNumber\": " + versionNumber
                + ", \"name\": \"Grafana\", \"authenticationType\": \"NONE\"}")), "versionNumber");
    }

    @Test
    void rejectsFieldsTheRequestDoesNotAccept() {
        assertRejected(() -> McpTemplateInput.newTemplate(template("versionNumber", "1")), "versionNumber");
        assertRejected(() -> McpTemplateInput.newTemplate(template("transport", "\"STDIO\"")), "transport");
        assertRejected(() -> McpTemplateInput.enabled(json("{\"enabled\": true, \"name\": \"Grafana\"}")), "name");
    }

    @ParameterizedTest
    @ValueSource(strings = { "null", "[]", "\"text\"" })
    void rejectsABodyThatIsNotAnObject(String body) {
        assertRejected(() -> McpTemplateInput.newTemplate(json(body)), "JSON object");
    }

    @Test
    void readsWhetherToEnable() {
        assertThat(McpTemplateInput.enabled(json("{\"enabled\": true}"))).isTrue();
        assertThat(McpTemplateInput.enabled(json("{\"enabled\": false}"))).isFalse();
        assertRejected(() -> McpTemplateInput.enabled(json("{}")), "enabled");
        assertRejected(() -> McpTemplateInput.enabled(json("{\"enabled\": \"true\"}")), "enabled");
    }

    private static McpTemplateInput withHeaders(String headers) {
        return McpTemplateInput.newTemplate(template("headers", headers));
    }

    private static String headers(int count) {
        return IntStream.range(0, count).mapToObj(index -> "{\"name\": \"X-" + index + "\"}")
                .collect(Collectors.joining(",", "[", "]"));
    }

    /** A valid template with one field set to this JSON value. */
    private static JsonNode template(String field, String value) {
        var template = JSON.createObjectNode().put("name", "Grafana").put("authenticationType", "NONE");
        return template.set(field, json(value));
    }

    private static String quoted(String text) {
        return JSON.writeValueAsString(text);
    }

    private static JsonNode json(String text) {
        return JSON.readTree(text);
    }

    private static void assertRejected(ThrowingCallable call, String message) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(ApiException.class,
                        exception -> assertThat(exception.code()).isEqualTo(ApiException.INVALID_REQUEST))
                .hasMessageContaining(message);
    }
}
