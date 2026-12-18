package dev.xiaohanglyu.incidentcopilot.tool.builtin;

import java.util.List;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.RiskLevel;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolPermission;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolPermissionTarget;
import org.springframework.stereotype.Component;

/** Reads one incident of the current project. */
@Component
class GetIncidentTool implements CopilotTool {

    private static final CopilotToolDefinition DEFINITION = CopilotToolDefinition.builtIn("get_incident",
            "Returns the report details and current status of one incident in the current project.",
            RiskLevel.READ_ONLY, """
                {
                  "type": "object",
                  "properties": {
                    "incidentId": {
                      "type": "string",
                      "description": "The incident ID, as returned by search_incidents.",
                      "format": "uuid"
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
