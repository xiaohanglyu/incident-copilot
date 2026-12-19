package dev.xiaohanglyu.incidentcopilot.model.client;

import java.util.Set;

import dev.xiaohanglyu.incidentcopilot.model.domain.ConnectionOutcome;

/**
 * What a provider's model list endpoint answered.
 *
 * @param modelNames the {@code id} of each listed model; empty unless {@code CONNECTED}
 * @param failure a short, safe description of what went wrong, such as an exception
 *        class or an HTTP status; never a message, a URL or a body. Null when connected.
 */
public record ProviderAnswer(ConnectionOutcome outcome, Set<String> modelNames, String failure) {

    static ProviderAnswer connected(Set<String> modelNames) {
        return new ProviderAnswer(ConnectionOutcome.CONNECTED, Set.copyOf(modelNames), null);
    }

    static ProviderAnswer failed(ConnectionOutcome outcome, String failure) {
        return new ProviderAnswer(outcome, Set.of(), failure);
    }
}
