package dev.xiaohanglyu.incidentcopilot.tool.service;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.service.ProjectAdministration;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.tool.config.ToolProperties;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.dto.ToolView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Every {@link CopilotTool} bean, registered once at startup and kept in memory, sorted
 * by name. A tool named in {@link ToolProperties#disabled()} is registered as
 * unavailable. A duplicate name, or a disabled name no tool has, stops the backend.
 */
@Service
public class ToolRegistry {

    private static final Logger log = LoggerFactory.getLogger(ToolRegistry.class);

    private final List<CopilotToolDefinition> tools;
    private final ProjectAdministration projectAdministration;

    public ToolRegistry(List<CopilotTool> registeredTools, ToolProperties properties,
            ProjectAdministration projectAdministration) {
        this.projectAdministration = projectAdministration;

        Set<String> names = new HashSet<>();
        for (CopilotTool tool : registeredTools) {
            if (!names.add(tool.definition().name())) {
                throw new IllegalStateException("Two tools are named " + tool.definition().name());
            }
        }
        for (String name : properties.disabled()) {
            if (!names.contains(name)) {
                throw new IllegalStateException("incident-copilot.ai.tools.disabled names no registered tool: " + name);
            }
        }

        tools = registeredTools.stream()
                .map(CopilotTool::definition)
                .map(tool -> properties.disabled().contains(tool.name()) ? tool.unavailable() : tool)
                .sorted(Comparator.comparing(CopilotToolDefinition::name))
                .toList();
        log.info("Tool registry loaded: tools={} unavailable={}", tools.size(),
                tools.stream().filter(tool -> !tool.available()).map(CopilotToolDefinition::name).toList());
    }

    /** All registered tools, available or not, by name. */
    public PageResponse<ToolView> listTools(Map<String, String> parameters) {
        PageQuery query = PageQuery.from(parameters, Set.of());
        return PageResponse.slice(tools.stream().map(ToolView::from).toList(), query);
    }

    /** The tools available to the project, by name. An unknown project is a 404. */
    public PageResponse<ToolView> listProjectTools(UUID projectId, Map<String, String> parameters) {
        PageQuery query = PageQuery.from(parameters, Set.of());
        projectAdministration.find(projectId);

        log.debug("Listing project tools: projectId={}", projectId);
        return PageResponse.slice(availableTools().stream().map(ToolView::from).toList(), query);
    }

    /** The tools that can be used now, by name. */
    public List<CopilotToolDefinition> availableTools() {
        return tools.stream().filter(CopilotToolDefinition::available).toList();
    }
}
