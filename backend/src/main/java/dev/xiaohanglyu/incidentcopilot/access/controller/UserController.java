package dev.xiaohanglyu.incidentcopilot.access.controller;

import java.util.Map;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.dto.RoleDefinition;
import dev.xiaohanglyu.incidentcopilot.access.dto.RolesRequest;
import dev.xiaohanglyu.incidentcopilot.access.dto.StatusRequest;
import dev.xiaohanglyu.incidentcopilot.access.dto.UserDetail;
import dev.xiaohanglyu.incidentcopilot.access.dto.UserSummary;
import dev.xiaohanglyu.incidentcopilot.access.service.AccessDiscovery;
import dev.xiaohanglyu.incidentcopilot.access.service.UserAdministration;
import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Admin-only account management and the role catalog. */
@RestController
class UserController {

    private static final String ADMIN_ONLY = "@accessGuard.hasPermission(authentication, 'MANAGE_USERS_AND_ROLES')";

    private final UserAdministration userAdministration;

    UserController(UserAdministration userAdministration) {
        this.userAdministration = userAdministration;
    }

    @GetMapping("/api/v1/roles")
    @PreAuthorize(ADMIN_ONLY)
    PageResponse<RoleDefinition> listRoles(@RequestParam Map<String, String> parameters) {
        return AccessDiscovery.findRoleDefinitions(parameters);
    }

    @GetMapping("/api/v1/users")
    @PreAuthorize(ADMIN_ONLY)
    PageResponse<UserSummary> listUsers(@RequestParam Map<String, String> parameters) {
        return userAdministration.search(parameters);
    }

    @GetMapping("/api/v1/users/{userId}")
    @PreAuthorize(ADMIN_ONLY)
    UserDetail getUser(@PathVariable UUID userId) {
        return userAdministration.findDetail(userId);
    }

    @PutMapping("/api/v1/users/{userId}/roles")
    @PreAuthorize(ADMIN_ONLY)
    ResponseEntity<Void> replaceRoles(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID userId,
            @RequestBody RolesRequest request) {
        userAdministration.replaceGlobalRoles(actor.userId(), userId, request.roles());
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/api/v1/users/{userId}/status")
    @PreAuthorize(ADMIN_ONLY)
    ResponseEntity<Void> changeStatus(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID userId,
            @RequestBody StatusRequest request) {
        userAdministration.changeStatus(actor.userId(), userId, request.status());
        return ResponseEntity.noContent().build();
    }
}
