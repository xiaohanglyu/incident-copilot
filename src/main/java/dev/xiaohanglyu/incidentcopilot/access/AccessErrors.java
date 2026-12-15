package dev.xiaohanglyu.incidentcopilot.access;

import dev.xiaohanglyu.incidentcopilot.platform.web.ApiException;
import org.springframework.http.HttpStatus;

/** The access management failures of spec 003, section 7, with their status and code. */
final class AccessErrors {

    static final String INVALID_REQUEST = "INVALID_REQUEST";
    static final String USER_DISABLED = "USER_DISABLED";
    static final String AUTHORIZATION_UNAVAILABLE = "AUTHORIZATION_UNAVAILABLE";

    private AccessErrors() {
    }

    static ApiException invalidRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, INVALID_REQUEST, message);
    }

    static ApiException invalidRole() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ROLE", "Unknown role.");
    }

    static ApiException invalidRoleScope() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ROLE_SCOPE",
                "The role cannot be assigned here.");
    }

    static ApiException userNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User not found.");
    }

    static ApiException projectNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "PROJECT_NOT_FOUND", "Project not found.");
    }

    static ApiException selfModification() {
        return new ApiException(HttpStatus.CONFLICT, "SELF_MODIFICATION_NOT_ALLOWED",
                "You cannot change your own roles or status.");
    }

    static ApiException lastActiveAdmin() {
        return new ApiException(HttpStatus.CONFLICT, "LAST_ACTIVE_ADMIN",
                "At least one active admin must remain.");
    }

    static ApiException lastActiveProjectOwner() {
        return new ApiException(HttpStatus.CONFLICT, "LAST_ACTIVE_PROJECT_OWNER",
                "An active project needs at least one active owner.");
    }

    static ApiException projectNameExists() {
        return new ApiException(HttpStatus.CONFLICT, "PROJECT_NAME_ALREADY_EXISTS",
                "A project with this name already exists.");
    }

    static ApiException userDisabledConflict() {
        return new ApiException(HttpStatus.CONFLICT, USER_DISABLED, "The user is disabled.");
    }

    static ApiException authorizationUnavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, AUTHORIZATION_UNAVAILABLE,
                "Access checks are temporarily unavailable. Try again later.");
    }
}
