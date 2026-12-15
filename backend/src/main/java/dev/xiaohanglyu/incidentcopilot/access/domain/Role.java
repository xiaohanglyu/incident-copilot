package dev.xiaohanglyu.incidentcopilot.access.domain;

import java.util.Arrays;
import java.util.Optional;

/** The four roles of the MVP. Custom roles are out of scope. */
public enum Role {

    ADMIN(RoleScope.GLOBAL),
    PROJECT_OWNER(RoleScope.PROJECT),
    ON_CALL_ENGINEER(RoleScope.PROJECT),
    STAKEHOLDER(RoleScope.PROJECT);

    private final RoleScope scope;

    Role(RoleScope scope) {
        this.scope = scope;
    }

    public RoleScope scope() {
        return scope;
    }

    /** The role with this exact code, if there is one. */
    public static Optional<Role> fromCode(String code) {
        return Arrays.stream(values()).filter(role -> role.name().equals(code)).findFirst();
    }
}
