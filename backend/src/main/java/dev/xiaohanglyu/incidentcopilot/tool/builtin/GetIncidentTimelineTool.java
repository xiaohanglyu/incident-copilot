package dev.xiaohanglyu.incidentcopilot.tool.builtin;

import java.util.List;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.RiskLevel;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolPermission;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolPermissionTarget;
import org.springframework.stereotype.Component;

/** Reads the timeline of one incident of the current project. */
@Component
class GetIncidentTimelineTool implements CopilotTool {

    private static final CopilotToolDefinition DEFINITION = CopilotToolDefinition.builtIn("get_incident_timeline",
            "Returns the events of one incident in the current project, ordered by version, with their timestamps"
                    + " and status changes.",
            RiskLevel.READ_ONLY, """
                {
                  "type": "object",
                  "properties": {
                    "incidentId": {
                      "type": "string",
                      "description": "The incident ID, as returned by search_incidents.",
                      "format": "uuid"
                    },
                    "page": {
                      "type": "integer",
                      "description": "The zero-based page. Defaults to 0.",
                      "minimum": 0
                    },
                    "size": {
                      "type": "integer",
                      "description": "Results per page, from 1 to 100. Defaults to 10.",
                      "minimum": 1,
                      "maximum": 100
                    }
                  },
                  "required": ["incidentId"],
                  "additionalProperties": false
                }""",
            List.of(new ToolPermission(Permission.CONTINUE_INVESTIGATION, ToolPermissionTarget.CURRENT_INCIDENT),
                    new ToolPermission(Permission.VIEW_INCIDENT, ToolPermissionTarget.RETURNED_INCIDENTS)));

    @Override
    public CopilotToolDefinition definition() {
        return DEFINITION;
    }
}
