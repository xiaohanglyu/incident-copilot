package dev.xiaohanglyu.incidentcopilot.tool.builtin;

import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.domain.Severity;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentFilter;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentManagement;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolChecks;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolContext;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.hibernate.validator.constraints.CodePointLength;
import org.springframework.stereotype.Component;

/** Finds incidents of the current project. */
@Component
class SearchIncidentsTool implements CopilotTool<SearchIncidentsTool.Input, PageResponse<SearchIncidentsTool.Match>> {

    record Input(
            @JsonPropertyDescription("An exact incident number, such as INC-7K2D-9QXA-3M4P, or part of a title.")
            @NotNull @CodePointLength(max = 200)
            @Pattern(groups = ToolChecks.Syntax.class, regexp = ToolChecks.CONTAINS_TEXT) String query,
            @JsonPropertyDescription(IncidentParameters.PAGE) @Min(IncidentParameters.FIRST_PAGE) Integer page,
            @JsonPropertyDescription(IncidentParameters.SIZE)
            @Min(IncidentParameters.MIN_SIZE) @Max(IncidentParameters.MAX_SIZE) Integer size) {}

    private static final CopilotToolDefinition DEFINITION = CopilotToolDefinition.builtIn("search_incidents",
            "Finds incidents in the current project whose incident number equals the query or whose title "
                    + "contains it, ignoring case. Returns summaries with their incidentId, newest first.",
            CopilotToolDefinition.INCIDENT);

    record Match(UUID incidentId, String incidentNumber, String title, Severity severity, IncidentStatus status) {}

    private final IncidentManagement incidents;

    SearchIncidentsTool(IncidentManagement incidents) {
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
    public PageResponse<SearchIncidentsTool.Match> execute(ToolContext context, Input input) {
        PageQuery pageQuery = IncidentParameters.page(input.page(), input.size());
        IncidentFilter filter = IncidentFilter.from(Map.of("query", input.query()));
        var page = incidents.list(context.actorId(), context.projectId(), filter, pageQuery);

        var matches = page.content().stream().map(incident -> new Match(incident.id(), incident.incidentNumber(),
                incident.title(), incident.severity(), incident.status())).toList();
        return new PageResponse<>(matches, page.page(), page.size(), page.totalElements(), page.totalPages());
    }
}
