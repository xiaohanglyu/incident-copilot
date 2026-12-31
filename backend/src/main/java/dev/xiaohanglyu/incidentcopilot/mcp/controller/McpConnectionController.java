package dev.xiaohanglyu.incidentcopilot.mcp.controller;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpConnectionInput;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpConnectionSummary;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpConnectionView;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpUpgradeProposal;
import dev.xiaohanglyu.incidentcopilot.mcp.service.McpConnectionManagement;
import dev.xiaohanglyu.incidentcopilot.mcp.service.McpConnectionUpgrade;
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

@RestController
@RequestMapping("/api/v1/projects/{projectId}/mcp-connections")
@PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'MANAGE_MCP_CONNECTIONS')")
class McpConnectionController {

    private final McpConnectionManagement connectionManagement;
    private final McpConnectionUpgrade connectionUpgrade;

    McpConnectionController(McpConnectionManagement connectionManagement, McpConnectionUpgrade connectionUpgrade) {
        this.connectionManagement = connectionManagement;
        this.connectionUpgrade = connectionUpgrade;
    }

    @GetMapping
    PageResponse<McpConnectionSummary> listConnections(@PathVariable UUID projectId,
            @RequestParam Map<String, String> parameters) {
        return connectionManagement.list(projectId, PageQuery.from(parameters, Set.of()));
    }

    @PostMapping
    ResponseEntity<McpConnectionView> createConnection(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @RequestBody JsonNode body) {
        McpConnectionView connection = connectionManagement.create(actor.userId(), projectId,
                McpConnectionInput.parseNewConnection(body));
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{connectionId}").buildAndExpand(connection.id()).toUri()).body(connection);
    }

    @GetMapping("/{connectionId}")
    McpConnectionView getConnection(@PathVariable UUID projectId, @PathVariable UUID connectionId) {
        return connectionManagement.get(projectId, connectionId);
    }

    @PutMapping("/{connectionId}")
    McpConnectionView saveConnection(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID projectId,
            @PathVariable UUID connectionId, @RequestBody JsonNode body) {
        return connectionManagement.saveEdit(actor.userId(), projectId, connectionId,
                McpConnectionInput.parseEdit(body));
    }

    @PatchMapping("/{connectionId}/enabled")
    McpConnectionView changeEnabled(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID projectId,
            @PathVariable UUID connectionId, @RequestBody JsonNode body) {
        return connectionManagement.changeEnabled(actor.userId(), projectId, connectionId,
                McpConnectionInput.isEnabled(body));
    }

    @PostMapping("/{connectionId}/test")
    McpConnectionView testConnection(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID projectId,
            @PathVariable UUID connectionId) {
        return connectionManagement.testConnection(actor.userId(), projectId, connectionId);
    }

    @GetMapping("/{connectionId}/upgrade")
    McpUpgradeProposal getUpgradeProposal(@PathVariable UUID projectId, @PathVariable UUID connectionId) {
        return connectionUpgrade.propose(projectId, connectionId);
    }

    @PostMapping("/{connectionId}/upgrade")
    McpConnectionView upgradeConnection(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID connectionId, @RequestBody JsonNode body) {
        return connectionUpgrade.upgrade(actor.userId(), projectId, connectionId,
                McpConnectionInput.parseUpgrade(body));
    }

    @DeleteMapping("/{connectionId}")
    ResponseEntity<Void> deleteConnection(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID connectionId) {
        connectionManagement.delete(actor.userId(), projectId, connectionId);
        return ResponseEntity.noContent().build();
    }
}
