package dev.xiaohanglyu.incidentcopilot.model.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How the backend calls a model.
 *
 * @param timeout the deadline for one whole call, from the request to the last streamed
 *        text. Past it the call is cancelled and answers {@code MODEL_TIMEOUT}.
 */
@ConfigurationProperties("incident-copilot.ai.invocation")
public record ModelInvocationProperties(@DefaultValue("120s") Duration timeout) {

    public ModelInvocationProperties {
        if (timeout == null || timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("incident-copilot.ai.invocation.timeout must be a positive duration");
        }
    }
}
