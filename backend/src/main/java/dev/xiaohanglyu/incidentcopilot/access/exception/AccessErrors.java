package dev.xiaohanglyu.incidentcopilot.access.exception;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import org.springframework.http.HttpStatus;

/**
 * The access management failures of spec 003, section 7, with their status and code.
 */
public final class AccessErrors {

    public static final String USER_DISABLED = "USER_DISABLED";
    static final String AUTHORIZATION_UNAVAILABLE = "AUTHORIZATION_UNAVAILABLE";

    private AccessErrors() {
    }

    public static ApiException invalidRole() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ROLE", "Unknown role.");
    }

    public static ApiException invalidRoleScope() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ROLE_SCOPE",
                "The role cannot be assigned here.");
    }

    public static ApiException userNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User not found.");
    }

    public static ApiException projectNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "PROJECT_NOT_FOUND", "Project not found.");
    }

    public static ApiException selfModification() {
        return new ApiException(HttpStatus.CONFLICT, "SELF_MODIFICATION_NOT_ALLOWED",
                "You cannot change your own roles or status.");
    }

    public static ApiException lastActiveAdmin() {
        return new ApiException(HttpStatus.CONFLICT, "LAST_ACTIVE_ADMIN",
                "At least one active admin must remain.");
    }

    public static ApiException lastActiveProjectOwner() {
        return new ApiException(HttpStatus.CONFLICT, "LAST_ACTIVE_PROJECT_OWNER",
                "An active project needs at least one active owner.");
    }

    public static ApiException ambiguousEmail() {
        return new ApiException(HttpStatus.CONFLICT, "AMBIGUOUS_EMAIL",
                "More than one account uses this email. Add the user by their user ID instead.");
    }

    public static ApiException alreadyProjectMember() {
        return new ApiException(HttpStatus.CONFLICT, "ALREADY_PROJECT_MEMBER",
                "The user is already a member of this project. Change their roles instead.");
    }

    public static ApiException projectNameExists() {
        return new ApiException(HttpStatus.CONFLICT, "PROJECT_NAME_ALREADY_EXISTS",
                "A project with this name already exists.");
    }

    public static ApiException userDisabledConflict() {
        return new ApiException(HttpStatus.CONFLICT, USER_DISABLED, "The user is disabled.");
    }

    public static ApiException authorizationUnavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, AUTHORIZATION_UNAVAILABLE,
                "Access checks are temporarily unavailable. Try again later.");
    }
}
