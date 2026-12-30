package dev.xiaohanglyu.incidentcopilot.model.dto;

import dev.xiaohanglyu.incidentcopilot.model.domain.CredentialStatus;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelProvider;

/**
 * A provider in API responses: never its endpoint, key or configuration.
 */
public record ProviderView(String id, String name, String type, boolean enabled, CredentialStatus credentialStatus,
        boolean available) {

    public static ProviderView from(ModelProvider provider) {
        return new ProviderView(provider.id(), provider.name(), provider.type(), provider.enabled(),
                provider.credentialStatus(), provider.isAvailable());
    }
}
