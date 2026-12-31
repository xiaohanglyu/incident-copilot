package dev.xiaohanglyu.incidentcopilot.mcp.controller;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpTemplateView;
import dev.xiaohanglyu.incidentcopilot.mcp.service.McpConnectionManagement;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The enabled templates a project's connections can be configured from.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/mcp-templates")
@PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'MANAGE_MCP_CONNECTIONS')")
class ProjectMcpTemplateController {

    private final McpConnectionManagement connectionManagement;

    ProjectMcpTemplateController(McpConnectionManagement connectionManagement) {
        this.connectionManagement = connectionManagement;
    }

    @GetMapping
    PageResponse<McpTemplateView> listAvailableTemplates(@PathVariable UUID projectId,
            @RequestParam Map<String, String> parameters) {
        return connectionManagement.listAvailableTemplates(projectId, PageQuery.from(parameters, Set.of()));
    }
}
