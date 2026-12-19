package dev.xiaohanglyu.incidentcopilot.incident.domain;

/** What one entry of an incident's history records. */
public enum IncidentEventType {

    /** The incident was reported. No previous status; the new status is OPEN. */
    CREATED,
    /** Reported details were corrected. No status changed. */
    DETAILS_UPDATED,
    /** One lifecycle transition, with its reason when one was given. */
    STATUS_CHANGED
}
