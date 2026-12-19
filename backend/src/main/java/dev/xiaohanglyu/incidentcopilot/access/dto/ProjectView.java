package dev.xiaohanglyu.incidentcopilot.access.dto;

import java.time.Instant;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;

public record ProjectView(UUID id, String name, String description, AccountStatus status, UUID createdBy,
        Instant createdAt, Instant updatedAt) {
}
