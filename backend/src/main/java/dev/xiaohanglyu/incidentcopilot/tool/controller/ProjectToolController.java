package dev.xiaohanglyu.incidentcopilot.tool.controller;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.tool.dto.ToolView;
import dev.xiaohanglyu.incidentcopilot.tool.service.ToolRegistry;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The tools available in one project. The grant is read again on every request, so a
 * removed role blocks the next one.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/tools")
@PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'VIEW_PROJECT_TOOLS')")
class ProjectToolController {

    private final ToolRegistry toolRegistry;

    ProjectToolController(ToolRegistry toolRegistry) {
        this.toolRegistry = toolRegistry;
    }

    @GetMapping
    PageResponse<ToolView> listProjectTools(@PathVariable UUID projectId,
            @RequestParam Map<String, String> parameters) {
        return toolRegistry.listProjectTools(projectId, PageQuery.from(parameters, Set.of()));
    }
}
