package dev.xiaohanglyu.incidentcopilot.agent.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The limits on answering one investigation Send. All must be positive.
 *
 * @param maxDecisionRounds how many times the model may decide what to do next
 * @param maxToolCalls the attempted tool calls allowed across all rounds
 * @param maxConsecutiveToolFailures the failures in a row, across rounds, that end tool use
 * @param timeout the deadline from admission through the final reply, including any summary
 */
@ConfigurationProperties("incident-copilot.ai.agent-loop")
public record AgentLoopProperties(@DefaultValue("10") int maxDecisionRounds, @DefaultValue("15") int maxToolCalls,
        @DefaultValue("3") int maxConsecutiveToolFailures, @DefaultValue("120s") Duration timeout) {

    public AgentLoopProperties {
        if (maxDecisionRounds <= 0 || maxToolCalls <= 0 || maxConsecutiveToolFailures <= 0
                || timeout == null || !timeout.isPositive()) {
            throw new IllegalArgumentException("Every incident-copilot.ai.agent-loop limit must be positive");
        }
    }
}
