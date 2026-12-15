package dev.xiaohanglyu.incidentcopilot.access;

import java.util.UUID;

/** The local user a sign-in resolved to. */
public record ProvisionedUser(UUID id, AccountStatus status, long sessionVersion) {
}
