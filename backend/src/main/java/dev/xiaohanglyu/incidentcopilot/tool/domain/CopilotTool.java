package dev.xiaohanglyu.incidentcopilot.tool.domain;

/**
 * A tool the copilot can offer to a model. Every Spring bean of this type is registered
 * at startup by the tool registry.
 */
public interface CopilotTool {

    CopilotToolDefinition definition();
}
