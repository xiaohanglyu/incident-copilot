package dev.xiaohanglyu.incidentcopilot.tool.builtin;

import java.util.List;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.RiskLevel;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolPermission;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolPermissionTarget;
import org.springframework.stereotype.Component;

/** Evaluates arithmetic, so the model does not have to. */
@Component
class CalculateTool implements CopilotTool {

    private static final CopilotToolDefinition DEFINITION = CopilotToolDefinition.builtIn("calculate",
            "Evaluates an arithmetic expression of decimal numbers, parentheses, and the operators + - * / and "
                    + "returns the numeric result.",
            RiskLevel.READ_ONLY, """
                {
                  "type": "object",
                  "properties": {
                    "expression": {
                      "type": "string",
                      "description": "For example (1200 - 950) / 1200 * 100.",
                      "pattern": "^[0-9.()+\\\\-*/ ]*[0-9][0-9.()+\\\\-*/ ]*$",
                      "maxLength": 500
                    }
                  },
                  "required": ["expression"],
                  "additionalProperties": false
                }""",
            List.of(new ToolPermission(Permission.CONTINUE_INVESTIGATION, ToolPermissionTarget.CURRENT_INCIDENT)));

    @Override
    public CopilotToolDefinition definition() {
        return DEFINITION;
    }
}
