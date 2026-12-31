package dev.xiaohanglyu.incidentcopilot.mcp.service;

import java.util.List;
import java.util.Map;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.mcp.client.McpServerClientFactory;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpAuthenticationType;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnectionHeader;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnectionSecrets;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpServerSettings;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpServerSettingsInput;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpServerSettingsInput.McpCredentialsInput;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpServerSettingsInput.McpHeaderInput;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * When a stored secret may be reused, and when the user must enter it again.
 */
class McpServerSettingsResolverTest {

    private static final String URL = "https://mcp.example.com/mcp";
    private static final McpHeaderInput KEPT_HEADER = new McpHeaderInput("x-team", null, true);
    private static final McpServerSettings STORED = new McpServerSettings(URL, McpAuthenticationType.BEARER_TOKEN, null,
            List.of(new McpConnectionHeader("X-Team", null, true)),
            new McpConnectionSecrets("token-1", null, null, null, Map.of("x-team", "hidden-1")));

    // Nothing here decrypts, so no encryptor is needed.
    private final McpServerSettingsResolver settingsResolver = new McpServerSettingsResolver(null,
            McpServerClientFactory.createDestinationValidator(false));

    @Test
    void keepsStoredSecretsWhileTheUrlStaysTheSame() {
        McpServerSettings settings = settingsResolver.resolve(McpAuthenticationType.BEARER_TOKEN,
                createInput(URL, null, KEPT_HEADER), STORED);

        assertThat(settings.secrets()).isEqualTo(STORED.secrets());
    }

    @Test
    void dropsTheSecretOfARemovedHeader() {
        assertThat(settingsResolver.resolve(McpAuthenticationType.BEARER_TOKEN, createInput(URL, null), STORED)
                .secrets()).isEqualTo(new McpConnectionSecrets("token-1", null, null, null, Map.of()));
    }

    @Test
    void asksForEverySecretWhenAnythingInTheUrlChanges() {
        McpCredentialsInput token = new McpCredentialsInput("token-2", null, null, null);

        for (String url : List.of("https://other.example.com/mcp", URL + "/", URL + "?a=1", "https://MCP.example.com/mcp")) {
            assertRefused(McpAuthenticationType.BEARER_TOKEN, createInput(url, null), "bearer token");
            assertRefused(McpAuthenticationType.BEARER_TOKEN, createInput(url, token, KEPT_HEADER), "x-team");
        }
    }

    @Test
    void asksForCredentialsWhenTheAuthenticationTypeChanges() {
        assertRefused(McpAuthenticationType.BASIC, createInput(URL, null, KEPT_HEADER), "username");

        assertThat(settingsResolver.resolve(McpAuthenticationType.NONE, createInput(URL, null, KEPT_HEADER), STORED)
                .secrets()).isEqualTo(new McpConnectionSecrets(null, null, null, null, Map.of("x-team", "hidden-1")));
    }

    @Test
    void refusesCredentialsOfAnotherAuthenticationType() {
        assertRefused(McpAuthenticationType.NONE,
                createInput(URL, new McpCredentialsInput("token-2", null, null, null)), "authentication type");
        assertRefused(McpAuthenticationType.BASIC,
                createInput(URL, new McpCredentialsInput(null, null, "ann", null)), "password");
    }

    @Test
    void refusesAnApiKeyHeaderThatIsMissingUnneededOrListedTwice() {
        McpCredentialsInput key = new McpCredentialsInput(null, "key-1", null, null);

        assertRefused(McpAuthenticationType.API_KEY, createInput(URL, key), "apiKeyHeaderName");
        assertRefused(McpAuthenticationType.BEARER_TOKEN, new McpServerSettingsInput(URL, List.of(), "X-Key", null),
                "apiKeyHeaderName");
        assertRefused(McpAuthenticationType.API_KEY, new McpServerSettingsInput(URL,
                List.of(new McpHeaderInput("x-key", "a", false)), "X-Key", key), "X-Key");
    }

    @Test
    void refusesAPrivateAddress() {
        assertRefused(McpAuthenticationType.NONE, createInput("https://169.254.169.254/latest", null), "url");
    }

    private void assertRefused(McpAuthenticationType authenticationType, McpServerSettingsInput input, String named) {
        assertThatThrownBy(() -> settingsResolver.resolve(authenticationType, input, STORED))
                .isInstanceOf(ApiException.class).hasMessageContaining(named);
    }

    private static McpServerSettingsInput createInput(String url, McpCredentialsInput credentials,
            McpHeaderInput... headers) {
        return new McpServerSettingsInput(url, List.of(headers), null, credentials);
    }
}
