package dev.xiaohanglyu.incidentcopilot.tool.domain;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What a tool declares about itself, and whether it can be used now.
 *
 * @param name the unique name a model calls the tool by, in lower snake case
 * @param inputSchema a JSON Schema for the tool's input object, limited to what
 *        {@link ToolInputValidator} supports
 * @param requiredPermissions what the caller must hold for the tool to run
 * @param available whether the tool can be used; an unavailable tool shows only in the
 *        global catalog
 */
public record CopilotToolDefinition(String name, String description, ToolSource source, RiskLevel riskLevel,
        JsonNode inputSchema, List<ToolPermission> requiredPermissions, boolean available) {

    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]{0,63}");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public CopilotToolDefinition {
        Objects.requireNonNull(name, "name");
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Tool name must be lower snake case: " + name);
        }
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("Tool " + name + " has no description");
        }
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(riskLevel, "riskLevel");
        ToolInputValidator.requireSupported(inputSchema);
        inputSchema = inputSchema.deepCopy();
        requiredPermissions = List.copyOf(requiredPermissions);
    }

    /** An available built-in tool, its input schema given as JSON text. */
    public static CopilotToolDefinition builtIn(String name, String description, RiskLevel riskLevel,
            String inputSchema, List<ToolPermission> requiredPermissions) {
        return new CopilotToolDefinition(name, description, ToolSource.BUILT_IN, riskLevel,
                JSON.readTree(inputSchema), requiredPermissions, true);
    }

    public CopilotToolDefinition unavailable() {
        return new CopilotToolDefinition(name, description, source, riskLevel, inputSchema, requiredPermissions,
                false);
    }
}
