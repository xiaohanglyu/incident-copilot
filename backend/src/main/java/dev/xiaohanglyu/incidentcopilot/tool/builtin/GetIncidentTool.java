package dev.xiaohanglyu.incidentcopilot.tool.builtin;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentView;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentManagement;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolContext;
import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Component;

/** Reads one incident of the current project. */
@Component
class GetIncidentTool implements CopilotTool<GetIncidentTool.Input, IncidentView> {

    record Input(
            @JsonPropertyDescription(IncidentParameters.INCIDENT_ID) @NotNull UUID incidentId) {}

    private static final CopilotToolDefinition DEFINITION = CopilotToolDefinition.builtIn("get_incident",
            "Returns the report details and current status of one incident in the current project.",
            CopilotToolDefinition.INCIDENT);

    private final IncidentManagement incidents;

    GetIncidentTool(IncidentManagement incidents) {
        this.incidents = incidents;
    }

    @Override
    public Class<Input> inputType() {
        return Input.class;
    }

    @Override
    public CopilotToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public IncidentView execute(ToolContext context, Input input) {
        return incidents.get(context.actorId(), context.projectId(), input.incidentId());
    }
}
