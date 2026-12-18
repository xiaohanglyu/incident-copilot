package dev.xiaohanglyu.incidentcopilot.tool.builtin;

import java.util.List;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.RiskLevel;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolPermission;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolPermissionTarget;
import org.springframework.stereotype.Component;

/** Tells the model the current time. */
@Component
class GetCurrentTimeTool implements CopilotTool {

    private static final CopilotToolDefinition DEFINITION = CopilotToolDefinition.builtIn("get_current_time",
            "Returns the current time in ISO 8601 with its UTC offset, in the given IANA time zone or in UTC.",
            RiskLevel.READ_ONLY, """
                {
                  "type": "object",
                  "properties": {
                    "timeZone": {
                      "type": "string",
                      "description": "An IANA time zone name, such as Europe/Berlin. Defaults to UTC.",
                      "pattern": "^[A-Za-z][A-Za-z0-9_+\\\\-]*(/[A-Za-z0-9_+\\\\-]+)*$",
                      "maxLength": 64
                    }
                  },
                  "required": [],
                  "additionalProperties": false
                }""",
            List.of(new ToolPermission(Permission.CONTINUE_INVESTIGATION, ToolPermissionTarget.CURRENT_INCIDENT)));

    @Override
    public CopilotToolDefinition definition() {
        return DEFINITION;
    }
}
