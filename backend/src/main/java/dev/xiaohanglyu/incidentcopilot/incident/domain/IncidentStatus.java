package dev.xiaohanglyu.incidentcopilot.incident.domain;

/**
 * Where an incident is in its lifecycle. Creation sets {@link #OPEN}; only the
 * transitions {@link IncidentTransition} lists move it on. {@link #CLOSED} and
 * {@link #CANCELLED} are final.
 */
public enum IncidentStatus {

    OPEN,
    INVESTIGATING,
    RESOLVED,
    CLOSED,

    /**
     * Ended without a resolution: a false alarm, a duplicate, or a report made by mistake.
     */
    CANCELLED;

    /**
     * Whether the reported details may still be corrected.
     */
    public boolean isEditable() {
        return this == OPEN || this == INVESTIGATING;
    }

    /**
     * Whether the investigator may send investigation messages: in OPEN the first one
     * starts the investigation. Later statuses keep conversations read-only.
     */
    public boolean canAcceptInvestigationMessages() {
        return this == OPEN || this == INVESTIGATING;
    }
}
