package dev.xiaohanglyu.incidentcopilot.model.domain;

/**
 * Whether a provider has the key its endpoint needs. Never says what the key is.
 */
public enum CredentialStatus {
    /**
     * The endpoint is keyless: no {@code api-key} is configured.
     */
    NOT_REQUIRED,

    /**
     * A key is configured and not blank.
     */
    CONFIGURED,

    /**
     * A key is declared but resolved to nothing, for example an unset variable.
     */
    MISSING;

    public static CredentialStatus of(String apiKey) {
        if (apiKey == null) {
            return NOT_REQUIRED;
        }
        return apiKey.isBlank() ? MISSING : CONFIGURED;
    }
}
