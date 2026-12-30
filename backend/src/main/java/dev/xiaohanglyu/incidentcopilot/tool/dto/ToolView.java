package dev.xiaohanglyu.incidentcopilot.tool.dto;

import java.util.List;

import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.RiskLevel;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolPermission;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolSource;
import tools.jackson.databind.JsonNode;

/**
 * A tool in catalog responses. Holds no credentials or connection settings.
 */
public record ToolView(String name, String description, ToolSource source, RiskLevel riskLevel, boolean available,
        JsonNode inputSchema, List<ToolPermission> requiredPermissions) {

    public static ToolView from(CopilotToolDefinition tool, JsonNode schema) {
        return new ToolView(tool.name(), tool.description(), tool.source(), tool.riskLevel(), tool.available(),
                schema, tool.requiredPermissions());
    }
}
