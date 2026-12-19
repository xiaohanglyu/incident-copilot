package dev.xiaohanglyu.incidentcopilot.access.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.Role;

public record UserDetail(UUID id, String displayName, String email, AccountStatus status, List<Role> globalRoles,
        Instant lastLoginAt, Instant createdAt, Instant updatedAt, Instant disabledAt, UUID disabledBy) {
}
