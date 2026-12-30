package dev.xiaohanglyu.incidentcopilot.investigation.exception;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Investigation chat's own errors. Model and incident errors keep their own codes.
 */
public final class InvestigationErrors {

    private static final String REPLY_INTERRUPTED = "REPLY_INTERRUPTED";

    private InvestigationErrors() {
    }

    public static ApiException sessionNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "INVESTIGATION_SESSION_NOT_FOUND",
                "Investigation session not found.");
    }

    public static ApiException defaultSessionExists() {
        return new ApiException(HttpStatus.CONFLICT, "DEFAULT_SESSION_EXISTS",
                "The incident already has a conversation. Reload it and send there.");
    }

    public static ApiException replyPending() {
        return new ApiException(HttpStatus.CONFLICT, "REPLY_PENDING",
                "The model is still answering the previous message.");
    }

    public static ApiException investigationNotActive() {
        return new ApiException(HttpStatus.CONFLICT, "INVESTIGATION_NOT_ACTIVE",
                "Messages can be sent only while the incident is open or being investigated.");
    }

    public static ApiException sessionVersionConflict() {
        return new ApiException(HttpStatus.CONFLICT, "INVESTIGATION_SESSION_VERSION_CONFLICT",
                "The conversation changed since you loaded it. Reload it and try again.");
    }

    public static ApiException replyInterrupted() {
        return new ApiException(HttpStatus.CONFLICT, REPLY_INTERRUPTED,
                "The reply was not saved: the investigation ended or you can no longer send.");
    }

    public static boolean isReplyInterrupted(Throwable failure) {
        return failure instanceof ApiException error && REPLY_INTERRUPTED.equals(error.code());
    }
}
