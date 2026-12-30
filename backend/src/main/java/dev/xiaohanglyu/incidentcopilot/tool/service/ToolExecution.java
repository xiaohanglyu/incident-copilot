package dev.xiaohanglyu.incidentcopilot.tool.service;

import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentAccess.ProjectAccess;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.InvestigationScope;
import dev.xiaohanglyu.incidentcopilot.tool.domain.RiskLevel;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolContext;
import dev.xiaohanglyu.incidentcopilot.tool.dto.ToolExecutionView;
import dev.xiaohanglyu.incidentcopilot.tool.exception.ToolErrors;
import dev.xiaohanglyu.incidentcopilot.tool.repository.ToolExecutions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

@Service
public class ToolExecution {
    private static final Logger log = LoggerFactory.getLogger(ToolExecution.class);
    private final ToolAccess access;
    private final ToolRegistry registry;
    private final ToolExecutions executions;
    private final ToolDispatcher dispatcher;

    ToolExecution(ToolAccess access, ToolRegistry registry, ToolExecutions executions, ToolDispatcher dispatcher) {
        this.access = access;
        this.registry = registry;
        this.executions = executions;
        this.dispatcher = dispatcher;
    }

    /**
     * The tools the actor may run in this investigation now, whatever their source.
     */
    public List<ToolRegistry.Registration> listAuthorizedTools(UUID actor, InvestigationScope scope) {
        ProjectAccess project = access.authorize(actor, scope);
        return registry.registrations().stream()
                .filter(registration -> registration.definition().available()
                        && registration.definition().riskLevel() == RiskLevel.READ_ONLY
                        && access.hasPermissions(project, registration.definition()))
                .toList();
    }

    public ToolExecutionView execute(UUID requestId, UUID actor, InvestigationScope scope, JsonNode body) {
        return execute(requestId, actor, scope, body, ChronoUnit.FOREVER.getDuration());
    }

    /**
     * Runs one tool call and records its outcome. Each audit write commits independently.
     * Never hold a transaction while waiting on a handler.
     *
     * @param remainingTime the time the caller has left, which can only shorten the tool timeout
     */
    public ToolExecutionView execute(UUID requestId, UUID actor, InvestigationScope scope, JsonNode body,
            Duration remainingTime) {
        long start = System.nanoTime();
        try {
            return run(requestId, actor, scope, body, remainingTime, start);
        } catch (DataAccessException failure) {
            throw ToolErrors.storageUnavailable();
        }
    }

    private ToolExecutionView run(UUID requestId, UUID actor, InvestigationScope scope, JsonNode body,
            Duration remainingTime, long start) {
        InvestigationScope verified = null;
        ProjectAccess project;
        ToolRegistry.Registration registration;
        try {
            project = access.authorize(actor, scope);
            verified = scope;

            if (body == null || !body.path("toolName").isString()) {
                throw ToolErrors.invalid();
            }
            registration = registry.find(body.get("toolName").asString()).orElseThrow(ToolErrors::missing);
        } catch (ApiException failure) {
            executions.reject(requestId, actor, verified, failure.code(), elapsed(start));
            throw failure;
        }

        var definition = registration.definition();
        UUID id = executions.start(requestId, actor, scope, definition.name());
        log.debug("Tool execution started: executionId={} tool={}", id, definition.name());
        JsonNode output;
        try {
            validate(project, definition, body);
            output = dispatcher.invoke(registration.handler(), new ToolContext(actor, scope.projectId()),
                    body.get("arguments"), remainingTime);
        } catch (ApiException failure) {
            finish(id, elapsed(start), failure.code());
            throw failure;
        }

        long duration = elapsed(start);
        finish(id, duration, null);
        return new ToolExecutionView(id, definition.name(), "SUCCEEDED", output, duration);
    }

    private void validate(ProjectAccess project, CopilotToolDefinition definition, JsonNode body) {
        if (!definition.available()) {
            throw ToolErrors.unavailable();
        }

        if (definition.riskLevel() != RiskLevel.READ_ONLY) {
            throw ToolErrors.denied();
        }
        access.requirePermissions(project, definition);

        if (body.size() != 2 || !body.has("arguments")) {
            throw ToolErrors.invalid();
        }
    }

    private void finish(UUID id, long duration, String errorCode) {
        // A stopped call still needs its outcome saved, and an interrupted thread gets no connection.
        boolean isInterrupted = Thread.interrupted();
        try {
            if (!executions.finish(id, duration, errorCode)) {
                throw ToolErrors.storageUnavailable();
            }
        } finally {
            if (isInterrupted) {
                Thread.currentThread().interrupt();
            }
        }
        log.debug("Tool execution finished: executionId={} durationMs={} errorCode={}", id, duration, errorCode);
    }

    private static long elapsed(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }
}
