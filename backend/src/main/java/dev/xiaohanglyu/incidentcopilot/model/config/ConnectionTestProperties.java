package dev.xiaohanglyu.incidentcopilot.model.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How an admin's provider connection test runs.
 *
 * @param timeout the deadline for one whole test, from connecting to reading the answer.
 *        Past it the test reports {@code TIMEOUT}.
 */
@ConfigurationProperties("incident-copilot.ai.connection-test")
public record ConnectionTestProperties(@DefaultValue("10s") Duration timeout) {

    public ConnectionTestProperties {
        if (timeout == null || timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("incident-copilot.ai.connection-test.timeout must be a positive duration");
        }
    }
}
