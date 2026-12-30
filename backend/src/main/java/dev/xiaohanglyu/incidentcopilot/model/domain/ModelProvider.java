package dev.xiaohanglyu.incidentcopilot.model.domain;

/**
 * A configured provider, as the registry describes it. Holds no key.
 *
 * @param credentialStatus whether the key the endpoint needs is there
 */
public record ModelProvider(String id, String name, String type, boolean enabled, CredentialStatus credentialStatus) {

    /**
     * Enabled, with every key it needs. Says nothing about whether the endpoint answers.
     */
    public boolean isAvailable() {
        return enabled && credentialStatus != CredentialStatus.MISSING;
    }
}
