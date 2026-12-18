package dev.xiaohanglyu.incidentcopilot.tool.builtin;

import java.util.List;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.RiskLevel;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolPermission;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolPermissionTarget;
import org.springframework.stereotype.Component;

/** Converts between Unix seconds and ISO 8601 timestamps. */
@Component
class ConvertTimestampTool implements CopilotTool {

    private static final CopilotToolDefinition DEFINITION = CopilotToolDefinition.builtIn("convert_timestamp",
            "Converts a timestamp given as integer Unix seconds or as ISO 8601 with an offset. Returns the same "
                    + "instant in Unix seconds and in ISO 8601 with the offset of the given IANA time zone, or UTC.",
            RiskLevel.READ_ONLY, """
                {
                  "type": "object",
                  "properties": {
                    "timestamp": {
                      "type": ["integer", "string"],
                      "description": "Unix seconds, such as 1767225600, or ISO 8601 with an offset, such as 2026-01-01T00:00:00Z.",
                      "pattern": "^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}(:[0-9]{2}([.][0-9]{1,9})?)?(Z|[+-][0-9]{2}:[0-9]{2})$"
                    },
                    "timeZone": {
                      "type": "string",
                      "description": "An IANA time zone name, such as Europe/Berlin. Defaults to UTC.",
                      "pattern": "^[A-Za-z][A-Za-z0-9_+\\\\-]*(/[A-Za-z0-9_+\\\\-]+)*$",
                      "maxLength": 64
                    }
                  },
                  "required": ["timestamp"],
                  "additionalProperties": false
                }""",
            List.of(new ToolPermission(Permission.CONTINUE_INVESTIGATION, ToolPermissionTarget.CURRENT_INCIDENT)));

    @Override
    public CopilotToolDefinition definition() {
        return DEFINITION;
    }
}
