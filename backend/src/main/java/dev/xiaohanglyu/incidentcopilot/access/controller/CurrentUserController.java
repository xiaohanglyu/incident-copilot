package dev.xiaohanglyu.incidentcopilot.access.controller;

import java.util.Map;

import dev.xiaohanglyu.incidentcopilot.access.dto.PermissionGrant;
import dev.xiaohanglyu.incidentcopilot.access.dto.RoleAssignment;
import dev.xiaohanglyu.incidentcopilot.access.dto.UserProfile;
import dev.xiaohanglyu.incidentcopilot.access.repository.UserRepository;
import dev.xiaohanglyu.incidentcopilot.access.service.AccessDiscovery;
import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The signed-in user's own profile, roles, and permissions. The user comes from the
 * session alone; there is no parameter that could select someone else. A user with no
 * roles gets empty pages, not an error.
 */
@RestController
class CurrentUserController {

    private final UserRepository userRepository;
    private final AccessDiscovery accessDiscovery;

    CurrentUserController(UserRepository userRepository, AccessDiscovery accessDiscovery) {
        this.userRepository = userRepository;
        this.accessDiscovery = accessDiscovery;
    }

    @GetMapping("/api/v1/me")
    @PreAuthorize("isAuthenticated()")
    ResponseEntity<UserProfile> getCurrentUser(@AuthenticationPrincipal AuthenticatedUser authenticatedUser) {
        UserProfile profile = userRepository.findProfile(authenticatedUser.userId())
                .orElseThrow(() -> new InsufficientAuthenticationException("The session's user no longer exists"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(profile);
    }

    @GetMapping("/api/v1/me/roles")
    @PreAuthorize("isAuthenticated()")
    PageResponse<RoleAssignment> getCurrentRoles(@AuthenticationPrincipal AuthenticatedUser authenticatedUser,
            @RequestParam Map<String, String> parameters) {
        return accessDiscovery.findRoles(authenticatedUser.userId(), parameters);
    }

    @GetMapping("/api/v1/me/permissions")
    @PreAuthorize("isAuthenticated()")
    PageResponse<PermissionGrant> getCurrentPermissions(
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser, @RequestParam Map<String, String> parameters) {
        return accessDiscovery.findPermissions(authenticatedUser.userId(), parameters);
    }
}
