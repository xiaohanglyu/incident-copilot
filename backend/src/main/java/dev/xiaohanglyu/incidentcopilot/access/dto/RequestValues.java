package dev.xiaohanglyu.incidentcopilot.access.dto;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.Role;
import dev.xiaohanglyu.incidentcopilot.access.domain.RoleScope;
import dev.xiaohanglyu.incidentcopilot.access.exception.AccessErrors;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;

/**
 * Checks request values that name roles and statuses, with the 400 codes of spec 003.
 */
public final class RequestValues {

    static final int MAX_PROJECT_NAME_LENGTH = 100;

    private RequestValues() {
    }

    /**
     * A set of distinct roles that may all be assigned at this scope. Unknown codes are
     * {@code INVALID_ROLE}, roles of the other scope {@code INVALID_ROLE_SCOPE}, and a
     * missing array, a null entry, or a repeated role {@code INVALID_REQUEST}.
     */
    public static Set<Role> roles(List<String> codes, RoleScope scope, boolean isEmptyAllowed) {
        if (codes == null) {
            throw ApiException.invalidRequest("roles is required.");
        }

        if (codes.isEmpty() && !isEmptyAllowed) {
            throw ApiException.invalidRequest("roles must not be empty.");
        }
        Set<Role> roles = EnumSet.noneOf(Role.class);
        for (String code : codes) {
            if (code == null) {
                throw ApiException.invalidRequest("roles must not contain null.");
            }
            Role role = Role.fromCode(code).orElseThrow(AccessErrors::invalidRole);

            if (role.scope() != scope) {
                throw AccessErrors.invalidRoleScope();
            }

            if (!roles.add(role)) {
                throw ApiException.invalidRequest("roles must not repeat a role.");
            }
        }
        return roles;
    }

    public static AccountStatus status(String value) {
        if (value != null) {
            for (AccountStatus status : AccountStatus.values()) {
                if (status.name().equals(value)) {
                    return status;
                }
            }
        }
        throw ApiException.invalidRequest("status must be ACTIVE or DISABLED.");
    }

    /**
     * A trimmed, nonblank project name of at most 100 characters.
     */
    public static String projectName(String value) {
        if (value == null || value.isBlank()) {
            throw ApiException.invalidRequest("name is required.");
        }
        String name = value.strip();

        if (name.length() > MAX_PROJECT_NAME_LENGTH) {
            throw ApiException.invalidRequest("name must be at most " + MAX_PROJECT_NAME_LENGTH + " characters.");
        }
        return name;
    }

    /**
     * A description, with blank meaning none.
     */
    public static String description(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
