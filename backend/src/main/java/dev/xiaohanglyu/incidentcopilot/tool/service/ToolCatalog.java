package dev.xiaohanglyu.incidentcopilot.tool.service;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.service.ProjectAdministration;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.tool.dto.ToolView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class ToolCatalog {

    private static final Logger log = LoggerFactory.getLogger(ToolCatalog.class);
    private final ToolRegistry registry;
    private final ProjectAdministration projectAdministration;

    public ToolCatalog(ToolRegistry registry, ProjectAdministration projectAdministration) {
        this.registry = registry;
        this.projectAdministration = projectAdministration;
    }

    /** All registered tools, available or not, by name. */
    public PageResponse<ToolView> listTools(Map<String, String> parameters) {
        PageQuery query = PageQuery.from(parameters, Set.of());
        return PageResponse.slice(registry.registrations().stream()
                .map(entry -> ToolView.from(entry.definition(), entry.schema())).toList(), query);
    }

    /** The tools available to the project, by name. An unknown project is a 404. */
    public PageResponse<ToolView> listProjectTools(UUID projectId, Map<String, String> parameters) {
        PageQuery query = PageQuery.from(parameters, Set.of());
        projectAdministration.find(projectId);

        log.debug("Listing project tools: projectId={}", projectId);
        return PageResponse.slice(registry.registrations().stream()
                .filter(entry -> entry.definition().available())
                .map(entry -> ToolView.from(entry.definition(), entry.schema())).toList(), query);
    }
}
