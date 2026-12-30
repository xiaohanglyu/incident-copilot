package dev.xiaohanglyu.incidentcopilot.access.domain;

import java.util.UUID;

/**
 * The local user a sign-in resolved to.
 */
public record ProvisionedUser(UUID id, AccountStatus status, long sessionVersion) {
}
