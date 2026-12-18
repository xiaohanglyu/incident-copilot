package dev.xiaohanglyu.incidentcopilot.tool.builtin;

import java.util.List;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.RiskLevel;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolPermission;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolPermissionTarget;
import org.springframework.stereotype.Component;

/** Finds incidents of the current project. */
@Component
class SearchIncidentsTool implements CopilotTool {

    private static final CopilotToolDefinition DEFINITION = CopilotToolDefinition.builtIn("search_incidents",
            "Finds incidents in the current project whose incident number equals the query or whose title "
                    + "contains it, ignoring case. Returns summaries with their incidentId, newest first.",
            RiskLevel.READ_ONLY, """
                {
                  "type": "object",
                  "properties": {
                    "query": {
                      "type": "string",
                      "description": "An exact incident number, such as INC-7K2D-9QXA-3M4P, or part of a title.",
                      "pattern": "\\\\S",
                      "maxLength": 200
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
                  "required": ["query"],
                  "additionalProperties": false
                }""",
            List.of(new ToolPermission(Permission.CONTINUE_INVESTIGATION, ToolPermissionTarget.CURRENT_INCIDENT),
                    new ToolPermission(Permission.VIEW_INCIDENT, ToolPermissionTarget.RETURNED_INCIDENTS)));

    @Override
    public CopilotToolDefinition definition() {
        return DEFINITION;
    }
}
