package dev.xiaohanglyu.incidentcopilot.access.domain;

/**
 * Everything an actor may be allowed to do. The permission matrix defines which role
 * grants which permission, and how far.
 */
public enum Permission {

    MANAGE_USERS_AND_ROLES(Target.PLATFORM),
    MANAGE_PROJECTS(Target.PLATFORM),
    VIEW_PROJECT(Target.PROJECT_MAINTENANCE),
    MANAGE_PROJECT_METADATA(Target.PROJECT_MAINTENANCE),
    MANAGE_PROJECT_MEMBERS(Target.PROJECT_MAINTENANCE),
    VIEW_DOCUMENTS(Target.PROJECT_MAINTENANCE),
    MANAGE_DOCUMENTS(Target.PROJECT_MAINTENANCE),
    MANAGE_SKILLS(Target.PROJECT_OPERATION),
    VIEW_INCIDENT(Target.PROJECT_OPERATION),
    VIEW_REPORT(Target.PROJECT_OPERATION),
    CREATE_INCIDENT(Target.PROJECT_OPERATION),
    START_INVESTIGATION(Target.PROJECT_OPERATION),
    CONTINUE_INVESTIGATION(Target.PROJECT_OPERATION),
    VIEW_INVESTIGATION_HISTORY(Target.PROJECT_OPERATION),
    VIEW_RAW_EVIDENCE(Target.PROJECT_OPERATION),
    APPROVE_ACTION(Target.PROJECT_OPERATION),
    GENERATE_POSTMORTEM(Target.PROJECT_OPERATION),
    MANAGE_INCIDENT_STATUS(Target.PROJECT_OPERATION),
    MANAGE_STAKEHOLDER_ACCESS(Target.PROJECT_OPERATION),
    REVIEW_POSTMORTEM(Target.PROJECT_OPERATION),
    MANAGE_TOOL_INTEGRATIONS(Target.PLATFORM),
    MANAGE_MCP_CONNECTIONS(Target.PROJECT_MAINTENANCE),
    VIEW_TOOL_REGISTRY(Target.PLATFORM),
    VIEW_PROJECT_TOOLS(Target.PROJECT_MAINTENANCE),
    MANAGE_MODEL_CONFIGURATION(Target.PLATFORM),
    VIEW_AUDIT_LOGS(Target.PLATFORM),
    MANAGE_FAULT_LAB(Target.PLATFORM);

    /**
     * What the permission is checked against. A platform permission needs no project.
     * Maintaining a project stays possible for admins while it is disabled; operations
     * inside a project do not.
     */
    enum Target {
        PLATFORM,
        PROJECT_MAINTENANCE,
        PROJECT_OPERATION
    }

    private final Target target;

    Permission(Target target) {
        this.target = target;
    }

    public boolean isPlatformWide() {
        return target == Target.PLATFORM;
    }

    public boolean isProjectMaintenance() {
        return target == Target.PROJECT_MAINTENANCE;
    }
}
