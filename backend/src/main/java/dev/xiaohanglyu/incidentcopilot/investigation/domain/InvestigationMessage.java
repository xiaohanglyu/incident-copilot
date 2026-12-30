package dev.xiaohanglyu.incidentcopilot.investigation.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * A stored investigation message.
 *
 * @param modelId the model that answered; null for the user's own messages
 */
public record InvestigationMessage(UUID id, UUID sessionId, long sequence, MessageRole role, String content,
        MessageStatus status, String modelId, Instant createdAt, Instant updatedAt) {

    /**
     * Leaves the content out, so a logged message never carries chat content.
     */
    @Override
    public String toString() {
        return "InvestigationMessage[id=" + id + ", sessionId=" + sessionId + ", sequence=" + sequence + ", role="
                + role + ", status=" + status + "]";
    }
}
