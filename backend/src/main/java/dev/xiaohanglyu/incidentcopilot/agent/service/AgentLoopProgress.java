package dev.xiaohanglyu.incidentcopilot.agent.service;

import java.util.ArrayList;
import java.util.List;

import dev.xiaohanglyu.incidentcopilot.agent.config.AgentLoopProperties;
import dev.xiaohanglyu.incidentcopilot.agent.domain.StopReason;
import org.springframework.ai.chat.messages.Message;

/**
 * How far one turn has come: its counts against the limits, and the tool requests and
 * results exchanged so far. It lives only as long as the turn and is never saved or logged
 * beyond its counts.
 */
final class AgentLoopProgress {

    private final AgentLoopProperties limits;
    private final List<Message> toolExchanges = new ArrayList<>();
    private int decisionRounds;
    private int toolCalls;
    private int consecutiveToolFailures;
    private StopReason stopReason;
    private volatile boolean isCancelled;

    AgentLoopProgress(AgentLoopProperties limits) {
        this.limits = limits;
    }

    void startDecisionRound() {
        decisionRounds++;
    }

    void recordToolSuccess() {
        toolCalls++;
        consecutiveToolFailures = 0;
    }

    void recordToolFailure() {
        toolCalls++;
        consecutiveToolFailures++;
    }

    void addToolExchange(Message requests, Message results) {
        toolExchanges.add(requests);
        toolExchanges.add(results);
    }

    /**
     * The limit that forbids another tool call, failures before calls, or null.
     */
    StopReason findReachedToolLimit() {
        if (consecutiveToolFailures >= limits.maxConsecutiveToolFailures()) {
            return StopReason.MAX_CONSECUTIVE_FAILURES;
        }

        if (toolCalls >= limits.maxToolCalls()) {
            return StopReason.MAX_TOOL_CALLS;
        }
        return null;
    }

    /**
     * The limit that forbids another decision round, tool limits before rounds, or null.
     */
    StopReason findReachedLimit() {
        StopReason toolLimit = findReachedToolLimit();

        if (toolLimit != null) {
            return toolLimit;
        }
        return decisionRounds >= limits.maxDecisionRounds() ? StopReason.MAX_ROUNDS : null;
    }

    void recordStopReason(StopReason reason) {
        stopReason = reason;
    }

    /**
     * Keeps work already under way from starting anything new.
     */
    void cancel() {
        isCancelled = true;
    }

    boolean isCancelled() {
        return isCancelled;
    }

    StopReason stopReason() {
        return stopReason;
    }

    int decisionRounds() {
        return decisionRounds;
    }

    int toolCalls() {
        return toolCalls;
    }

    List<Message> toolExchanges() {
        return List.copyOf(toolExchanges);
    }
}
