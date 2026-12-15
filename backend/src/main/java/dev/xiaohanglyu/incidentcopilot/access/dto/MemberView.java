package dev.xiaohanglyu.incidentcopilot.access.dto;

import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.Role;

public record MemberView(UUID userId, String displayName, String email, AccountStatus status, List<Role> roles) {
}
