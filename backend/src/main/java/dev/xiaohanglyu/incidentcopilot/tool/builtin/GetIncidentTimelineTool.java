package dev.xiaohanglyu.incidentcopilot.tool.builtin;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentEventView;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentManagement;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolContext;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Component;

/** Reads the timeline of one incident of the current project. */
@Component
class GetIncidentTimelineTool implements CopilotTool<GetIncidentTimelineTool.Input, PageResponse<IncidentEventView>> {

    record Input(
            @JsonPropertyDescription(IncidentParameters.INCIDENT_ID) @NotNull UUID incidentId,
            @JsonPropertyDescription(IncidentParameters.PAGE) @Min(IncidentParameters.FIRST_PAGE) Integer page,
            @JsonPropertyDescription(IncidentParameters.SIZE)
            @Min(IncidentParameters.MIN_SIZE) @Max(IncidentParameters.MAX_SIZE) Integer size) {}

    private static final CopilotToolDefinition DEFINITION = CopilotToolDefinition.builtIn("get_incident_timeline",
            "Returns the events of one incident in the current project, ordered by version, with their timestamps"
                    + " and status changes.",
            CopilotToolDefinition.INCIDENT);

    private final IncidentManagement incidents;

    GetIncidentTimelineTool(IncidentManagement incidents) {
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
    public PageResponse<IncidentEventView> execute(ToolContext context, Input input) {
        return incidents.timeline(context.actorId(), context.projectId(), input.incidentId(), IncidentParameters.page(input.page(), input.size()));
    }
}
