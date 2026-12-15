package dev.xiaohanglyu.incidentcopilot.access.dto;

import java.util.List;

/**
 * Adds an existing user to a project by exact email or local user ID, never both. The ID
 * is read as text so a malformed value fails validation after the access check.
 */
public record AddMemberRequest(String email, String userId, List<String> roles) {
}
