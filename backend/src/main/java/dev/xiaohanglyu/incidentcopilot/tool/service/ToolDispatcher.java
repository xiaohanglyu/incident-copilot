package dev.xiaohanglyu.incidentcopilot.tool.service;

import java.time.DateTimeException;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.incident.exception.IncidentErrors;
import dev.xiaohanglyu.incidentcopilot.tool.config.ToolExecutionProperties;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolContext;
import dev.xiaohanglyu.incidentcopilot.tool.exception.ToolErrors;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
class ToolDispatcher {
    private final ToolInputMapper inputs;
    private final ObjectMapper mapper;
    private final ToolExecutionProperties limits;

    ToolDispatcher(ObjectMapper mapper, ToolExecutionProperties limits, ToolInputMapper inputs) {
        this.inputs = inputs;
        this.mapper = mapper;
        this.limits = limits;
    }

    <I extends Record> JsonNode invoke(CopilotTool<I, ?> tool, ToolContext context, JsonNode arguments,
            Duration remainingTime) {
        I input = inputs.read(arguments, tool.inputType());

        // Only the waiting thread can publish a response or finalize the audit row.
        var task = new FutureTask<JsonNode>(() -> {
            JsonNode output = mapper.valueToTree(tool.execute(context, input));
            byte[] json = mapper.writeValueAsBytes(output);

            if (json.length > limits.maxResultBytes()) {
                throw ToolErrors.tooLarge();
            }
            return output;
        });

        long started = System.nanoTime();
        Duration timeout = remainingTime.compareTo(limits.timeout()) < 0 ? remainingTime : limits.timeout();
        long budget = TimeUnit.NANOSECONDS.convert(timeout);
        Thread.startVirtualThread(task);
        try {
            JsonNode output = task.get(budget - (System.nanoTime() - started), TimeUnit.NANOSECONDS);

            if (System.nanoTime() - started >= budget) {
                throw ToolErrors.timeout();
            }
            return output;
        } catch (TimeoutException expired) {
            task.cancel(true);
            throw ToolErrors.timeout();
        } catch (InterruptedException interrupted) {
            task.cancel(true);
            Thread.currentThread().interrupt();
            throw ToolErrors.failed();
        } catch (ExecutionException failure) {
            throw safeFailure(failure.getCause());
        }
    }

    private static ApiException safeFailure(Throwable cause) {
        return switch (cause) {
            case ApiException error -> switch (error.code()) {
                case "INCIDENT_NOT_FOUND" -> IncidentErrors.incidentNotFound();
                case "RESULT_TOO_LARGE" -> ToolErrors.tooLarge();
                case "INVALID_REQUEST", "INVALID_ARGUMENTS" -> ToolErrors.invalid();
                default -> ToolErrors.failed();
            };
            case AccessDeniedException denied -> IncidentErrors.incidentNotFound();
            case DateTimeException invalid -> ToolErrors.invalid();
            case ArithmeticException invalid -> ToolErrors.invalid();
            default -> ToolErrors.failed();
        };
    }
}
