package dev.xiaohanglyu.incidentcopilot.access.controller;

import java.util.Map;
import java.util.Set;

import dev.xiaohanglyu.incidentcopilot.access.dto.RoleDefinition;
import dev.xiaohanglyu.incidentcopilot.access.service.AccessDiscovery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/roles")
@PreAuthorize("@accessGuard.hasPermission(authentication, 'MANAGE_USERS_AND_ROLES')")
class RoleController {

    @GetMapping
    PageResponse<RoleDefinition> listRoles(@RequestParam Map<String, String> parameters) {
        return AccessDiscovery.findRoleDefinitions(PageQuery.from(parameters, Set.of()));
    }
}
