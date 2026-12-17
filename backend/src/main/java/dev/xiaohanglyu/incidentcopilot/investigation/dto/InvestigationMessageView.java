package dev.xiaohanglyu.incidentcopilot.investigation.dto;

import java.time.Instant;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.investigation.domain.InvestigationMessage;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.MessageRole;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.MessageStatus;

/** An investigation message as the API returns it. */
public record InvestigationMessageView(UUID id, long sequence, MessageRole role, String content,
        MessageStatus status, String modelId, Instant createdAt) {

    public static InvestigationMessageView from(InvestigationMessage message) {
        return new InvestigationMessageView(message.id(), message.sequence(), message.role(), message.content(),
                message.status(), message.modelId(), message.createdAt());
    }
}
