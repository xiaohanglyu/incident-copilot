package dev.xiaohanglyu.incidentcopilot.access.dto;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.Role;
import dev.xiaohanglyu.incidentcopilot.access.exception.AccessErrors;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;

/**
 * The admin user search: exact filters combined with AND, and one sort. Name and email
 * match ignoring case; a role matches a global or any project assignment.
 */
public record UserSearch(UUID id, String displayName, String email, Role role, AccountStatus status, Sort sort) {

    public static final Set<String> FILTERS = Set.of("id", "displayName", "email", "role", "status", "sort");

    /**
     * A whitelisted column and direction; the user ID breaks ties.
     */
    record Sort(String column, boolean isAscending) {

        private static final Map<String, String> COLUMNS = Map.of(
                "createdAt", "u.created_at",
                "displayName", "u.display_name",
                "lastLoginAt", "u.last_login_at");

        static final Sort DEFAULT = new Sort("u.created_at", false);

        static Sort parse(String value) {
            if (value == null) {
                return DEFAULT;
            }
            String[] parts = value.split(",", -1);
            String column = COLUMNS.get(parts[0]);

            if (column == null || parts.length > 2) {
                throw ApiException.invalidRequest("sort must be createdAt, displayName, or lastLoginAt.");
            }

            if (parts.length == 1 || parts[1].equalsIgnoreCase("asc")) {
                return new Sort(column, true);
            }

            if (parts[1].equalsIgnoreCase("desc")) {
                return new Sort(column, false);
            }
            throw ApiException.invalidRequest("sort direction must be asc or desc.");
        }

        String orderBy() {
            return column + (isAscending ? " ASC" : " DESC");
        }
    }

    public static UserSearch from(Map<String, String> parameters) {
        return new UserSearch(
                parseId(parameters.get("id")),
                parameters.get("displayName"),
                parameters.get("email"),
                parameters.get("role") == null ? null
                        : Role.fromCode(parameters.get("role")).orElseThrow(AccessErrors::invalidRole),
                parameters.get("status") == null ? null : RequestValues.status(parameters.get("status")),
                Sort.parse(parameters.get("sort")));
    }

    public String orderBy() {
        return sort.orderBy();
    }

    private static UUID parseId(String value) {
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            throw ApiException.invalidRequest("id must be a UUID.");
        }
    }
}
