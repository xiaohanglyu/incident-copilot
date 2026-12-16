package dev.xiaohanglyu.incidentcopilot.incident.exception;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import org.springframework.http.HttpStatus;

/** The incident management failures of spec 008, with their status and code. */
public final class IncidentErrors {

    public static final String POSTMORTEM_REVIEW_REQUIRED = "POSTMORTEM_REVIEW_REQUIRED";

    private IncidentErrors() {
    }

    public static ApiException incidentNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "INCIDENT_NOT_FOUND", "Incident not found.");
    }

    public static ApiException staleVersion() {
        return new ApiException(HttpStatus.CONFLICT, "INCIDENT_VERSION_CONFLICT",
                "Someone else changed this incident. Reload it and try again.");
    }

    public static ApiException notEditable() {
        return new ApiException(HttpStatus.CONFLICT, "INCIDENT_NOT_EDITABLE",
                "Details can be changed only while the incident is open or under investigation.");
    }

    public static ApiException transitionNotAllowed() {
        return new ApiException(HttpStatus.CONFLICT, "INCIDENT_TRANSITION_NOT_ALLOWED",
                "The incident cannot move to this status from its current one.");
    }

    public static ApiException reasonRequired() {
        return new ApiException(HttpStatus.BAD_REQUEST, "REASON_REQUIRED", "Give a reason to reopen the incident.");
    }

    public static ApiException postmortemReviewRequired() {
        return new ApiException(HttpStatus.CONFLICT, POSTMORTEM_REVIEW_REQUIRED,
                "The incident can be closed once the postmortem for this resolution is reviewed.");
    }

    public static ApiException numberUnavailable() {
        return new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INCIDENT_NUMBER_UNAVAILABLE",
                "The incident could not be created. Try again.");
    }
}
