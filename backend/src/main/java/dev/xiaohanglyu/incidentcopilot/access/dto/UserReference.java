package dev.xiaohanglyu.incidentcopilot.access.dto;

import java.util.UUID;

/**
 * A user named on another record, such as who reported an incident. The display name is null when the provider gave none.
 */
public record UserReference(UUID id, String displayName) {
}
