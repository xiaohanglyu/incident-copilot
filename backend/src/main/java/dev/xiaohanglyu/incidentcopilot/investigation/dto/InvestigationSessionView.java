package dev.xiaohanglyu.incidentcopilot.investigation.dto;

import java.time.Instant;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.incident.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.InvestigationSession;

/**
 * An investigation session as the API returns it.
 *
 * @param modelAvailable whether the session's model can be called now; history stays
 *        readable when it cannot
 */
public record InvestigationSessionView(UUID id, UUID incidentId, String title, boolean isDefault, String modelId,
        boolean modelAvailable, UserReference createdBy, Instant createdAt, Instant updatedAt, long version) {

    public static InvestigationSessionView from(InvestigationSession session, boolean modelAvailable) {
        return new InvestigationSessionView(session.id(), session.incidentId(), session.title(), session.isDefault(),
                session.modelId(), modelAvailable, session.createdBy(), session.createdAt(), session.updatedAt(),
                session.version());
    }
}
