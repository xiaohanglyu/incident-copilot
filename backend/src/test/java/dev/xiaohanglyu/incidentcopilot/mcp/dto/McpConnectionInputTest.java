package dev.xiaohanglyu.incidentcopilot.mcp.dto;

import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpServerSettingsInput.McpCredentialsInput;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpServerSettingsInput.McpHeaderInput;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What a connection request may say, and that a refusal never repeats a secret.
 */
class McpConnectionInputTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String TEMPLATE_ID = "0197f0a0-0000-7000-8000-000000000001";

    @Test
    void readsACompleteConnection() {
        McpConnectionInput.NewConnection connection = McpConnectionInput.parseNewConnection(readJson("""
                {"templateId": "%s", "templateVersionNumber": 3, "name": " Commits ", "description": " Main ",
                 "url": " https://mcp.example.com/mcp ", "apiKeyHeaderName": "X-Key",
                 "headers": [{"name": " X-Org ", "value": " main ", "isSecret": false},
                             {"name": "X-Kept", "isSecret": true}],
                 "credentials": {"apiKey": "key-1"}}
                """.formatted(TEMPLATE_ID)));

        assertThat(connection.templateId()).isEqualTo(UUID.fromString(TEMPLATE_ID));
        assertThat(connection.templateVersionNumber()).isEqualTo(3);
        assertThat(connection.input().name()).isEqualTo("Commits");
        assertThat(connection.input().description()).isEqualTo("Main");
        assertThat(connection.input().settings()).isEqualTo(new McpServerSettingsInput("https://mcp.example.com/mcp",
                List.of(new McpHeaderInput("X-Org", "main", false), new McpHeaderInput("X-Kept", null, true)),
                "X-Key", new McpCredentialsInput(null, "key-1", null, null)));
    }

    @Test
    void keepsTheSpacesOfAPassword() {
        McpServerSettingsInput settings = parseSettings("\"credentials\": {\"username\": \"ann\", \"password\": \" p w \"}");

        assertThat(settings.credentials().password()).isEqualTo(" p w ");
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{}", "{\"bearerToken\": null}", "{\"bearerToken\": \"\"}"})
    void treatsEmptyCredentialsAsNoneGiven(String credentials) {
        assertThat(parseSettings("\"credentials\": " + credentials).credentials()).isNull();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "\"url\": null | url",
            "\"url\": \"ftp://mcp.example.com\" | url",
            "\"url\": \"https://ann:secret-1@mcp.example.com\" | url",
            "\"headers\": [{\"name\": \"X-Org\", \"isSecret\": false}] | X-Org",
            "\"headers\": [{\"name\": \"X-Org\", \"value\": \"secret-1\\n\", \"isSecret\": true}, {\"name\": \"x-org\", \"value\": \"secret-1\", \"isSecret\": true}] | x-org",
            "\"headers\": [{\"name\": \"Authorization\", \"value\": \"secret-1\", \"isSecret\": true}] | Authorization",
            "\"headers\": [{\"name\": \"Mcp-Session-Id\", \"value\": \"secret-1\", \"isSecret\": true}] | Mcp-Session-Id",
            "\"apiKeyHeaderName\": \"Authorization\" | Authorization",
            "\"credentials\": {\"bearerToken\": \"secret-1\\u00e9\"} | bearerToken",
            "\"credentials\": {\"password\": \"secret-1\\n2\"} | password",
            "\"credentials\": {\"username\": \"secret-1:x\"} | username",
            "\"credentials\": {\"token\": \"secret-1\"} | token",
            "\"enabled\": true | enabled"})
    void refusesBrokenSettingsWithoutRepeatingASecret(String field, String named) {
        assertThatThrownBy(() -> parseSettings(field)).isInstanceOf(ApiException.class)
                .hasMessageContaining(named).message().doesNotContain("secret-1");
    }

    @Test
    void needsTheVersionAnEditOrUpgradeWasBasedOn() {
        String settings = "\"url\": \"https://mcp.example.com\"";

        assertThatThrownBy(() -> McpConnectionInput.parseEdit(readJson("{\"name\": \"A\", " + settings + "}")))
                .hasMessageContaining("version");
        assertThatThrownBy(() -> McpConnectionInput.parseUpgrade(readJson("{\"version\": 1, " + settings + "}")))
                .hasMessageContaining("templateVersionNumber");
        assertThatThrownBy(() -> McpConnectionInput.parseNewConnection(readJson("""
                {"templateId": "github", "templateVersionNumber": 1, "name": "A", %s}""".formatted(settings))))
                .hasMessageContaining("templateId");
    }

    @Test
    void hidesSecretsInItsTextForm() {
        assertThat(parseSettings("""
                "headers": [{"name": "X-Key", "value": "secret-1", "isSecret": true}],
                "credentials": {"bearerToken": "secret-2"}""").toString()).doesNotContain("secret-1", "secret-2");
    }

    private static McpServerSettingsInput parseSettings(String field) {
        String url = field.contains("\"url\"") ? "" : "\"url\": \"https://mcp.example.com\", ";
        return McpConnectionInput.parseEdit(readJson("{\"version\": 1, \"name\": \"A\", " + url + field + "}"))
                .input().settings();
    }

    private static JsonNode readJson(String json) {
        return JSON.readTree(json);
    }
}
