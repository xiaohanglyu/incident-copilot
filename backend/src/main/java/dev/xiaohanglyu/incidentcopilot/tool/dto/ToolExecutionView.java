package dev.xiaohanglyu.incidentcopilot.tool.dto;

import java.util.UUID;

import tools.jackson.databind.JsonNode;

public record ToolExecutionView(UUID executionId, String toolName, String status, JsonNode data, long durationMs) {}
