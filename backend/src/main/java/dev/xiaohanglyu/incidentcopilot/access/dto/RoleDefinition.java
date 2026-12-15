package dev.xiaohanglyu.incidentcopilot.access.dto;

import dev.xiaohanglyu.incidentcopilot.access.domain.Role;
import dev.xiaohanglyu.incidentcopilot.access.domain.RoleScope;

public record RoleDefinition(Role code, RoleScope scope) {
}
