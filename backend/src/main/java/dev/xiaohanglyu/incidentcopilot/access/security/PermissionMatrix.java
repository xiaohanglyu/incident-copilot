package dev.xiaohanglyu.incidentcopilot.access.security;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.domain.PermissionScope;
import dev.xiaohanglyu.incidentcopilot.access.domain.Role;

import static dev.xiaohanglyu.incidentcopilot.access.domain.Permission.*;
import static dev.xiaohanglyu.incidentcopilot.access.domain.PermissionScope.ALL;
import static dev.xiaohanglyu.incidentcopilot.access.domain.PermissionScope.OWN;
import static dev.xiaohanglyu.incidentcopilot.access.domain.PermissionScope.PROJECT;
import static dev.xiaohanglyu.incidentcopilot.access.domain.PermissionScope.PUBLISHED;
import static dev.xiaohanglyu.incidentcopilot.access.domain.PermissionScope.SHARED;

/**
 * The one place that says which role grants which permission, and how far. Discovery
 * ({@code /me/permissions}) and enforcement ({@link AccessPolicy}) both read it, so they
 * cannot disagree. A permission a role does not list is not granted.
 */
public final class PermissionMatrix {

    private static final Map<Role, Map<Permission, PermissionScope>> SCOPES = new EnumMap<>(Role.class);

    static {
        grant(Role.ADMIN, ALL, MANAGE_USERS_AND_ROLES, MANAGE_PROJECTS, VIEW_PROJECT, MANAGE_PROJECT_METADATA,
                MANAGE_PROJECT_MEMBERS, VIEW_DOCUMENTS, MANAGE_DOCUMENTS, MANAGE_SKILLS, VIEW_INCIDENT, VIEW_REPORT,
                CREATE_INCIDENT, VIEW_INVESTIGATION_HISTORY, VIEW_RAW_EVIDENCE, MANAGE_INCIDENT_STATUS, MANAGE_STAKEHOLDER_ACCESS,
                REVIEW_POSTMORTEM, MANAGE_TOOL_INTEGRATIONS, VIEW_TOOL_REGISTRY, VIEW_PROJECT_TOOLS,
                MANAGE_MODEL_CONFIGURATION, VIEW_AUDIT_LOGS, MANAGE_FAULT_LAB);
        // Only the assigned investigator acts on an investigation, an admin included.
        grant(Role.ADMIN, OWN, START_INVESTIGATION, CONTINUE_INVESTIGATION, APPROVE_ACTION, GENERATE_POSTMORTEM);

        grant(Role.PROJECT_OWNER, PROJECT, VIEW_PROJECT, MANAGE_PROJECT_METADATA, MANAGE_PROJECT_MEMBERS,
                VIEW_DOCUMENTS, MANAGE_DOCUMENTS, MANAGE_SKILLS, VIEW_INCIDENT, VIEW_REPORT, CREATE_INCIDENT,
                VIEW_INVESTIGATION_HISTORY, VIEW_RAW_EVIDENCE, MANAGE_INCIDENT_STATUS, MANAGE_STAKEHOLDER_ACCESS,
                REVIEW_POSTMORTEM, VIEW_PROJECT_TOOLS);
        grant(Role.PROJECT_OWNER, OWN, START_INVESTIGATION, CONTINUE_INVESTIGATION, APPROVE_ACTION,
                GENERATE_POSTMORTEM);

        grant(Role.ON_CALL_ENGINEER, PROJECT, VIEW_PROJECT, VIEW_DOCUMENTS, VIEW_INCIDENT, VIEW_REPORT, CREATE_INCIDENT,
                VIEW_PROJECT_TOOLS);
        grant(Role.ON_CALL_ENGINEER, OWN, START_INVESTIGATION, CONTINUE_INVESTIGATION, VIEW_INVESTIGATION_HISTORY,
                VIEW_RAW_EVIDENCE, APPROVE_ACTION, GENERATE_POSTMORTEM, MANAGE_INCIDENT_STATUS, REVIEW_POSTMORTEM);

        grant(Role.STAKEHOLDER, PROJECT, VIEW_PROJECT);
        grant(Role.STAKEHOLDER, SHARED, VIEW_INCIDENT, VIEW_REPORT);
        grant(Role.STAKEHOLDER, PUBLISHED, REVIEW_POSTMORTEM);
    }

    private PermissionMatrix() {
    }

    /** How far the role grants the permission, or empty when it does not grant it. */
    public static Optional<PermissionScope> scopeOf(Role role, Permission permission) {
        return Optional.ofNullable(SCOPES.getOrDefault(role, Map.of()).get(permission));
    }

    /** Every permission the role grants, with its scope. */
    public static Map<Permission, PermissionScope> permissionsOf(Role role) {
        return Map.copyOf(SCOPES.getOrDefault(role, Map.of()));
    }

    private static void grant(Role role, PermissionScope scope, Permission... permissions) {
        Map<Permission, PermissionScope> scopes = SCOPES.computeIfAbsent(role, key -> new EnumMap<>(Permission.class));
        for (Permission permission : permissions) {
            if (scopes.put(permission, scope) != null) {
                throw new IllegalStateException(role + " lists " + permission + " twice");
            }
        }
    }
}
