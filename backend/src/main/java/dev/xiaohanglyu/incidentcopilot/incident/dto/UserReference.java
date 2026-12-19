package dev.xiaohanglyu.incidentcopilot.incident.dto;

import java.util.UUID;

/** A user named on an incident. The display name is null when the provider gave none. */
public record UserReference(UUID id, String displayName) {
}
