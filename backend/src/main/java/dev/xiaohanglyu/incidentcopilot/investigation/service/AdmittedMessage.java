package dev.xiaohanglyu.incidentcopilot.investigation.service;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.model.domain.ModelCall;

/**
 * A message pair that has been committed and now waits for the model.
 *
 * @param replyId the pending assistant message to finish
 * @param call what to send: the system prompt, the incident, the session's completed turns, then the new
 *        prompt
 */
record AdmittedMessage(UUID projectId, UUID incidentId, UUID sessionId, UUID replyId, ModelCall call) {
}
