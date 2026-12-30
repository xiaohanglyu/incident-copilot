package dev.xiaohanglyu.incidentcopilot.mcp.controller;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpTemplateInput;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpTemplateSummary;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpTemplateVersionView;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpTemplateView;
import dev.xiaohanglyu.incidentcopilot.mcp.service.McpTemplateManagement;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import tools.jackson.databind.JsonNode;

/** Admin-only management of the global MCP templates and their version history. */
@RestController
@RequestMapping("/api/v1/mcp-templates")
@PreAuthorize("@accessGuard.hasPermission(authentication, 'MANAGE_TOOL_INTEGRATIONS')")
class McpTemplateController {

    private final McpTemplateManagement templateManagement;

    McpTemplateController(McpTemplateManagement templateManagement) {
        this.templateManagement = templateManagement;
    }

    @GetMapping
    PageResponse<McpTemplateSummary> listTemplates(@RequestParam Map<String, String> parameters) {
        return templateManagement.list(PageQuery.from(parameters, Set.of()));
    }

    @PostMapping
    ResponseEntity<McpTemplateView> createTemplate(@AuthenticationPrincipal AuthenticatedUser actor,
            @RequestBody JsonNode body) {
        McpTemplateView template = templateManagement.create(actor.userId(), McpTemplateInput.parseNewTemplate(body));
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{templateId}").buildAndExpand(template.id()).toUri()).body(template);
    }

    @GetMapping("/{templateId}")
    McpTemplateView getTemplate(@PathVariable UUID templateId) {
        return templateManagement.get(templateId);
    }

    @PutMapping("/{templateId}")
    McpTemplateView saveTemplate(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID templateId,
            @RequestBody JsonNode body) {
        return templateManagement.saveEdit(actor.userId(), templateId, McpTemplateInput.parseEdit(body));
    }

    @PatchMapping("/{templateId}/enabled")
    McpTemplateView changeEnabled(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID templateId,
            @RequestBody JsonNode body) {
        return templateManagement.changeEnabled(actor.userId(), templateId, McpTemplateInput.isEnabled(body));
    }

    @DeleteMapping("/{templateId}")
    ResponseEntity<Void> deleteTemplate(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID templateId) {
        templateManagement.delete(actor.userId(), templateId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{templateId}/versions")
    PageResponse<McpTemplateVersionView> listVersions(@PathVariable UUID templateId,
            @RequestParam Map<String, String> parameters) {
        return templateManagement.listVersions(templateId, PageQuery.from(parameters, Set.of()));
    }
}
