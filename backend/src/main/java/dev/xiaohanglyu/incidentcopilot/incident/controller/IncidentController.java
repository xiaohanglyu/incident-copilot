package dev.xiaohanglyu.incidentcopilot.incident.controller;

import java.util.Map;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentEventView;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentSummary;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentView;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentManagement;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import tools.jackson.databind.JsonNode;

/**
 * Incidents within one project. {@link IncidentManagement} checks the actor's grants on
 * every call, because what a user may do depends on the incident as well as the project.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/incidents")
class IncidentController {

    private static final String SIGNED_IN = "isAuthenticated()";

    private final IncidentManagement incidentManagement;

    IncidentController(IncidentManagement incidentManagement) {
        this.incidentManagement = incidentManagement;
    }

    @PreAuthorize(SIGNED_IN)
    @PostMapping
    ResponseEntity<IncidentView> createIncident(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @RequestBody JsonNode body) {
        IncidentView incident = incidentManagement.create(actor.userId(), projectId, body);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{incidentId}").buildAndExpand(incident.id()).toUri()).body(incident);
    }

    @PreAuthorize(SIGNED_IN)
    @GetMapping
    PageResponse<IncidentSummary> listIncidents(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @RequestParam Map<String, String> parameters) {
        return incidentManagement.list(actor.userId(), projectId, parameters);
    }

    @PreAuthorize(SIGNED_IN)
    @GetMapping("/{incidentId}")
    IncidentView getIncident(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID projectId,
            @PathVariable UUID incidentId) {
        return incidentManagement.get(actor.userId(), projectId, incidentId);
    }

    @PreAuthorize(SIGNED_IN)
    @PatchMapping("/{incidentId}")
    IncidentView updateIncident(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID projectId,
            @PathVariable UUID incidentId, @RequestBody JsonNode body) {
        return incidentManagement.updateDetails(actor.userId(), projectId, incidentId, body);
    }

    @PreAuthorize(SIGNED_IN)
    @PatchMapping("/{incidentId}/status")
    IncidentView changeStatus(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID projectId,
            @PathVariable UUID incidentId, @RequestBody JsonNode body) {
        return incidentManagement.changeStatus(actor.userId(), projectId, incidentId, body);
    }

    @PreAuthorize(SIGNED_IN)
    @GetMapping("/{incidentId}/timeline")
    PageResponse<IncidentEventView> getTimeline(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID incidentId, @RequestParam Map<String, String> parameters) {
        return incidentManagement.timeline(actor.userId(), projectId, incidentId, parameters);
    }
}
