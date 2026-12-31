package dev.xiaohanglyu.incidentcopilot.mcp.service;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.mcp.client.McpDestinationValidator;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpAuthenticationType;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnection;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnectionSecrets;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpServerSettings;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpServerSettingsInput;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpServerSettingsInput.McpCredentialsInput;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpServerSettingsInput.McpHeaderInput;
import org.springframework.stereotype.Component;

/**
 * Completes what a user entered into settings a server can be reached with. Stored secrets
 * fill the gaps only while the URL stays the same, so they never go to a new destination.
 */
@Component
class McpServerSettingsResolver {

    private static final McpCredentialsInput NO_CREDENTIALS = new McpCredentialsInput(null, null, null, null);

    private final McpCredentialEncryptor credentialEncryptor;
    private final McpDestinationValidator destinationValidator;

    McpServerSettingsResolver(McpCredentialEncryptor credentialEncryptor,
            McpDestinationValidator destinationValidator) {
        this.credentialEncryptor = credentialEncryptor;
        this.destinationValidator = destinationValidator;
    }

    /**
     * The settings stored for a connection, its secrets decrypted.
     */
    McpServerSettings readStored(McpConnection connection) {
        return new McpServerSettings(connection.url(), connection.template().authenticationType(),
                connection.apiKeyHeaderName(), connection.headers(),
                credentialEncryptor.decrypt(connection.encryptedCredentials()));
    }

    /**
     * @param stored the connection's current settings, or null for a new connection
     */
    McpServerSettings resolve(McpAuthenticationType authenticationType, McpServerSettingsInput input,
            McpServerSettings stored) {
        if (!destinationValidator.isConfigurable(input.url())) {
            throw ApiException.invalidRequest("url must not name this machine or a private network address.");
        }

        boolean canKeepSecrets = stored != null && stored.url().equals(input.url());
        requireApiKeyHeaderName(authenticationType, input);
        Map<String, String> headerValues = resolveHeaderValues(input.headers(), canKeepSecrets ? stored : null);
        McpConnectionSecrets secrets = resolveCredentials(authenticationType, input.credentials(),
                canKeepSecrets && stored.authenticationType() == authenticationType ? stored : null, headerValues);

        return new McpServerSettings(input.url(), authenticationType, input.apiKeyHeaderName(),
                input.headers().stream().map(McpHeaderInput::toHeader).toList(), secrets);
    }

    private static void requireApiKeyHeaderName(McpAuthenticationType authenticationType,
            McpServerSettingsInput input) {
        String apiKeyHeaderName = input.apiKeyHeaderName();

        if (authenticationType != McpAuthenticationType.API_KEY) {
            if (apiKeyHeaderName != null) {
                throw ApiException.invalidRequest("apiKeyHeaderName applies only to API key authentication.");
            }
            return;
        }

        if (apiKeyHeaderName == null) {
            throw ApiException.invalidRequest("apiKeyHeaderName is required.");
        }

        if (input.headers().stream().anyMatch(header -> header.name().equalsIgnoreCase(apiKeyHeaderName))) {
            throw ApiException.invalidRequest(
                    "Header " + apiKeyHeaderName + " already carries the API key, so it cannot be listed again.");
        }
    }

    private static Map<String, String> resolveHeaderValues(List<McpHeaderInput> headers, McpServerSettings kept) {
        Map<String, String> headerValues = new HashMap<>();
        for (McpHeaderInput header : headers) {
            if (!header.isSecret()) {
                continue;
            }

            String value = header.value();

            if (value == null && kept != null) {
                value = kept.secrets().headerValue(header.name());
            }

            if (value == null) {
                throw ApiException.invalidRequest("Enter a value for the secret header " + header.name()
                        + ". A new URL needs every secret again.");
            }
            headerValues.put(header.name().toLowerCase(Locale.ROOT), value);
        }
        return headerValues;
    }

    private static McpConnectionSecrets resolveCredentials(McpAuthenticationType authenticationType,
            McpCredentialsInput input, McpServerSettings kept, Map<String, String> headerValues) {
        if (input == null && kept != null) {
            McpConnectionSecrets stored = kept.secrets();
            return new McpConnectionSecrets(stored.bearerToken(), stored.apiKey(), stored.username(),
                    stored.password(), headerValues);
        }

        McpCredentialsInput credentials = input == null ? NO_CREDENTIALS : input;
        McpCredentialsInput accepted = switch (authenticationType) {
            case NONE -> NO_CREDENTIALS;
            case BEARER_TOKEN -> new McpCredentialsInput(
                    requireCredential(credentials.bearerToken(), "bearer token"), null, null, null);
            case API_KEY -> new McpCredentialsInput(null, requireCredential(credentials.apiKey(), "API key"), null,
                    null);
            case BASIC -> new McpCredentialsInput(null, null, requireCredential(credentials.username(), "username"),
                    requireCredential(credentials.password(), "password"));
        };

        if (!accepted.equals(credentials)) {
            throw ApiException.invalidRequest("credentials must match the template's authentication type.");
        }
        return new McpConnectionSecrets(accepted.bearerToken(), accepted.apiKey(), accepted.username(),
                accepted.password(), headerValues);
    }

    private static String requireCredential(String credential, String label) {
        if (credential == null) {
            throw ApiException.invalidRequest("Enter the " + label
                    + ". A new URL or authentication type needs the credentials again.");
        }
        return credential;
    }
}
