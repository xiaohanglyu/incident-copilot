package dev.xiaohanglyu.incidentcopilot.access.controller;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.dto.AddMemberRequest;
import dev.xiaohanglyu.incidentcopilot.access.dto.CreateProjectRequest;
import dev.xiaohanglyu.incidentcopilot.access.dto.MemberView;
import dev.xiaohanglyu.incidentcopilot.access.dto.ProjectView;
import dev.xiaohanglyu.incidentcopilot.access.dto.RolesRequest;
import dev.xiaohanglyu.incidentcopilot.access.dto.StatusRequest;
import dev.xiaohanglyu.incidentcopilot.access.service.ProjectAdministration;
import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import org.springframework.http.HttpStatus;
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

/** Projects and their members. */
@RestController
@RequestMapping("/api/v1/projects")
class ProjectController {

    private final ProjectAdministration projectAdministration;

    ProjectController(ProjectAdministration projectAdministration) {
        this.projectAdministration = projectAdministration;
    }

    @PostMapping
    @PreAuthorize("@accessGuard.hasPermission(authentication, 'MANAGE_PROJECTS')")
    ResponseEntity<ProjectView> createProject(@AuthenticationPrincipal AuthenticatedUser actor,
            @RequestBody CreateProjectRequest request) {
        ProjectView project = projectAdministration.create(actor.userId(), request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{projectId}").buildAndExpand(project.id()).toUri()).body(project);
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    PageResponse<ProjectView> listProjects(@AuthenticationPrincipal AuthenticatedUser actor,
            @RequestParam Map<String, String> parameters) {
        return projectAdministration.list(actor.userId(), PageQuery.from(parameters, Set.of()));
    }

    @GetMapping("/{projectId}")
    @PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'VIEW_PROJECT')")
    ProjectView getProject(@PathVariable UUID projectId) {
        return projectAdministration.find(projectId);
    }

    @PatchMapping("/{projectId}")
    @PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'MANAGE_PROJECT_METADATA')")
    ProjectView updateProject(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID projectId,
            @RequestBody JsonNode body) {
        return projectAdministration.updateMetadata(actor.userId(), projectId, body);
    }

    @PatchMapping("/{projectId}/status")
    @PreAuthorize("@accessGuard.hasPermission(authentication, 'MANAGE_PROJECTS')")
    ResponseEntity<Void> changeStatus(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID projectId,
            @RequestBody StatusRequest request) {
        projectAdministration.changeStatus(actor.userId(), projectId, request.status());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{projectId}/members")
    @PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'MANAGE_PROJECT_MEMBERS')")
    PageResponse<MemberView> listMembers(@PathVariable UUID projectId, @RequestParam Map<String, String> parameters) {
        return projectAdministration.listMembers(projectId, PageQuery.from(parameters, Set.of()));
    }

    @PostMapping("/{projectId}/members")
    @PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'MANAGE_PROJECT_MEMBERS')")
    ResponseEntity<MemberView> addMember(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID projectId,
            @RequestBody AddMemberRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(projectAdministration.addMember(actor.userId(), projectId, request));
    }

    @PutMapping("/{projectId}/members/{userId}/roles")
    @PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'MANAGE_PROJECT_MEMBERS')")
    ResponseEntity<Void> replaceMemberRoles(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID userId, @RequestBody RolesRequest request) {
        projectAdministration.replaceMemberRoles(actor.userId(), projectId, userId, request.roles());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{projectId}/members/{userId}")
    @PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'MANAGE_PROJECT_MEMBERS')")
    ResponseEntity<Void> removeMember(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID projectId,
            @PathVariable UUID userId) {
        projectAdministration.removeMember(actor.userId(), projectId, userId);
        return ResponseEntity.noContent().build();
    }
}
