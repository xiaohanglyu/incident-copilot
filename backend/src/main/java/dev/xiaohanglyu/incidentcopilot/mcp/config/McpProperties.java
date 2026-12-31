package dev.xiaohanglyu.incidentcopilot.mcp.config;

import java.util.Base64;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * MCP connection settings.
 *
 * @param credentialEncryptionKey 32 random bytes in Base64, which encrypt every stored
 *        connection secret. Without a valid one the backend does not start.
 * @param allowPrivateDestinations whether connections may reach this machine and private
 *        networks. For local development and tests only.
 */
@ConfigurationProperties("incident-copilot.mcp")
public record McpProperties(String credentialEncryptionKey, boolean allowPrivateDestinations) {

    private static final int KEY_BYTES = 32;

    public McpProperties {
        // The message never repeats the value, which may be a mistyped key.
        if (credentialEncryptionKey == null || !isValidKey(credentialEncryptionKey)) {
            throw new IllegalArgumentException("incident-copilot.mcp.credential-encryption-key "
                    + "(MCP_CREDENTIAL_ENCRYPTION_KEY) must be " + KEY_BYTES
                    + " bytes in Base64. Create one with: openssl rand -base64 " + KEY_BYTES);
        }
    }

    @Override
    public String toString() {
        return "McpProperties[allowPrivateDestinations=" + allowPrivateDestinations + "]";
    }

    private static boolean isValidKey(String key) {
        try {
            return Base64.getDecoder().decode(key).length == KEY_BYTES;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
