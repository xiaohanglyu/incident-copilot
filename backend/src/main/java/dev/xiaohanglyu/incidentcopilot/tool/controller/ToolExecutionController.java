package dev.xiaohanglyu.incidentcopilot.tool.controller;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import dev.xiaohanglyu.incidentcopilot.common.filter.RequestId;
import dev.xiaohanglyu.incidentcopilot.tool.domain.InvestigationScope;
import dev.xiaohanglyu.incidentcopilot.tool.dto.ToolExecutionView;
import dev.xiaohanglyu.incidentcopilot.tool.service.ToolExecution;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/incidents/{incidentId}/investigation-sessions/{sessionId}/tool-executions")
@PreAuthorize("isAuthenticated()")
class ToolExecutionController {
    private final ToolExecution execution;

    ToolExecutionController(ToolExecution execution) {
        this.execution = execution;
    }

    @PostMapping
    ToolExecutionView execute(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID projectId,
            @PathVariable UUID incidentId, @PathVariable UUID sessionId, @RequestBody(required = false) JsonNode body) {
        return execution.execute(UUID.fromString(RequestId.current()), actor.userId(),
                new InvestigationScope(projectId, incidentId, sessionId), body);
    }
}
