package dev.xiaohanglyu.incidentcopilot.access.controller;

import java.util.Map;
import java.util.Set;

import dev.xiaohanglyu.incidentcopilot.access.dto.PermissionGrant;
import dev.xiaohanglyu.incidentcopilot.access.dto.RoleAssignment;
import dev.xiaohanglyu.incidentcopilot.access.dto.UserProfile;
import dev.xiaohanglyu.incidentcopilot.access.service.AccessDiscovery;
import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The signed-in user's own profile, roles, and permissions. The user comes from the
 * session alone; there is no parameter that could select someone else. A user with no
 * roles gets empty pages, not an error.
 */
@RestController
@RequestMapping("/api/v1/me")
@PreAuthorize("isAuthenticated()")
class CurrentUserController {

    private final AccessDiscovery accessDiscovery;

    CurrentUserController(AccessDiscovery accessDiscovery) {
        this.accessDiscovery = accessDiscovery;
    }

    @GetMapping
    ResponseEntity<UserProfile> getCurrentUser(@AuthenticationPrincipal AuthenticatedUser authenticatedUser) {
        UserProfile profile = accessDiscovery.findProfile(authenticatedUser.userId());

        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(profile);
    }

    @GetMapping("/roles")
    PageResponse<RoleAssignment> getCurrentRoles(@AuthenticationPrincipal AuthenticatedUser authenticatedUser,
            @RequestParam Map<String, String> parameters) {
        return accessDiscovery.findRoles(authenticatedUser.userId(), PageQuery.from(parameters, Set.of()));
    }

    @GetMapping("/permissions")
    PageResponse<PermissionGrant> getCurrentPermissions(
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser, @RequestParam Map<String, String> parameters) {
        PageQuery page = PageQuery.from(parameters, Set.of());
        return accessDiscovery.findPermissions(authenticatedUser.userId(), page);
    }
}
