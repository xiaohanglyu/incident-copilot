package dev.xiaohanglyu.incidentcopilot.tool.controller;

import java.util.Map;
import java.util.Set;

import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.tool.dto.ToolView;
import dev.xiaohanglyu.incidentcopilot.tool.service.ToolCatalog;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The global tool catalog: every registered tool, including unavailable ones.
 */
@RestController
@RequestMapping("/api/v1/tools")
@PreAuthorize("@accessGuard.hasPermission(authentication, 'VIEW_TOOL_REGISTRY')")
class ToolController {

    private final ToolCatalog toolCatalog;

    ToolController(ToolCatalog toolCatalog) {
        this.toolCatalog = toolCatalog;
    }

    @GetMapping
    PageResponse<ToolView> listTools(@RequestParam Map<String, String> parameters) {
        return toolCatalog.listTools(PageQuery.from(parameters, Set.of()));
    }
}
