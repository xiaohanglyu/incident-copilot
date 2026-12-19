package dev.xiaohanglyu.incidentcopilot.access.controller;

import java.util.Map;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.dto.RolesRequest;
import dev.xiaohanglyu.incidentcopilot.access.dto.StatusRequest;
import dev.xiaohanglyu.incidentcopilot.access.dto.UserDetail;
import dev.xiaohanglyu.incidentcopilot.access.dto.UserSearch;
import dev.xiaohanglyu.incidentcopilot.access.dto.UserSummary;
import dev.xiaohanglyu.incidentcopilot.access.service.UserAdministration;
import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Admin-only account management. */
@RestController
@RequestMapping("/api/v1/users")
@PreAuthorize("@accessGuard.hasPermission(authentication, 'MANAGE_USERS_AND_ROLES')")
class UserController {

    private final UserAdministration userAdministration;

    UserController(UserAdministration userAdministration) {
        this.userAdministration = userAdministration;
    }

    @GetMapping
    PageResponse<UserSummary> listUsers(@RequestParam Map<String, String> parameters) {
        PageQuery page = PageQuery.from(parameters, UserSearch.FILTERS);
        return userAdministration.search(UserSearch.from(parameters), page);
    }

    @GetMapping("/{userId}")
    UserDetail getUser(@PathVariable UUID userId) {
        return userAdministration.findDetail(userId);
    }

    @PutMapping("/{userId}/roles")
    ResponseEntity<Void> replaceRoles(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID userId,
            @RequestBody RolesRequest request) {
        userAdministration.replaceGlobalRoles(actor.userId(), userId, request.roles());
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{userId}/status")
    ResponseEntity<Void> changeStatus(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID userId,
            @RequestBody StatusRequest request) {
        userAdministration.changeStatus(actor.userId(), userId, request.status());
        return ResponseEntity.noContent().build();
    }
}
