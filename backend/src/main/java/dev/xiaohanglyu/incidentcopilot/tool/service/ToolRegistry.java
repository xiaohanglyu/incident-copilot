package dev.xiaohanglyu.incidentcopilot.tool.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import dev.xiaohanglyu.incidentcopilot.tool.config.ToolProperties;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * Every {@link CopilotTool} bean, registered once at startup and kept in memory, sorted
 * by name. A tool named in {@link ToolProperties#disabled()} is registered as
 * unavailable. A duplicate name, or a disabled name no tool has, stops the backend.
 */
@Service
public class ToolRegistry {

    private static final Logger log = LoggerFactory.getLogger(ToolRegistry.class);

    public record Registration(CopilotToolDefinition definition, CopilotTool<?, ?> handler, JsonNode schema) {
        @Override
        public JsonNode schema() {
            return schema.deepCopy();
        }
    }

    private final Map<String, Registration> registrations = new TreeMap<>();

    public ToolRegistry(List<CopilotTool<?, ?>> tools, ToolProperties properties, ToolSchemas schemas) {
        for (CopilotTool<?, ?> tool : tools) {
            CopilotToolDefinition definition = tool.definition();
            String name = definition.name();

            if (properties.disabled().contains(name)) {
                definition = definition.unavailable();
            }
            var registration = new Registration(definition, tool, schemas.generate(tool.inputType()));

            if (registrations.putIfAbsent(name, registration) != null) {
                throw new IllegalStateException("Two tools are named " + name);
            }
        }

        for (String name : properties.disabled()) {
            if (!registrations.containsKey(name)) {
                throw new IllegalStateException("incident-copilot.ai.tools.disabled names no registered tool: " + name);
            }
        }
        log.info("Tool registry loaded: tools={} disabled={}", registrations.size(), properties.disabled());
    }

    public Optional<Registration> find(String name) {
        return Optional.ofNullable(registrations.get(name));
    }

    public List<Registration> registrations() {
        return List.copyOf(registrations.values());
    }
}
