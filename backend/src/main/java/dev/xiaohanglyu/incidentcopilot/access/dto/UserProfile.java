package dev.xiaohanglyu.incidentcopilot.access.dto;

import java.util.UUID;

/**
 * What a user may see about themselves. Identity provider claims, roles, and tokens are
 * deliberately absent.
 */
public record UserProfile(UUID id, String displayName, String email) {
}
