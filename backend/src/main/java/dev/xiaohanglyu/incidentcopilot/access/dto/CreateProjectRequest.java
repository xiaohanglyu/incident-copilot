package dev.xiaohanglyu.incidentcopilot.access.dto;

import java.util.List;
import java.util.UUID;

public record CreateProjectRequest(String name, String description, List<UUID> ownerIds) {
}
