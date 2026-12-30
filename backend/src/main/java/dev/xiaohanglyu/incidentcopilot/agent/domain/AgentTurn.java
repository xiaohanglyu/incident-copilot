package dev.xiaohanglyu.incidentcopilot.agent.domain;

import java.time.Instant;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.model.domain.ModelCall;
import dev.xiaohanglyu.incidentcopilot.tool.domain.InvestigationScope;

/**
 * One accepted Send, whose message pair is committed and now waits for an answer.
 *
 * @param requestId the HTTP request, which every tool execution of the turn records
 * @param replyId the pending assistant message to finish
 * @param modelCall what the first decision round sends: the system prompt, the incident, the
 *        session's completed turns, then the new prompt
 * @param admittedAt when the overall deadline started
 */
public record AgentTurn(UUID requestId, UUID replyId, InvestigationScope scope, ModelCall modelCall,
        Instant admittedAt) {
}
