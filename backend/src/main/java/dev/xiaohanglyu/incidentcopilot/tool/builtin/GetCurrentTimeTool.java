package dev.xiaohanglyu.incidentcopilot.tool.builtin;

import java.time.Clock;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolChecks;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolContext;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Component;

/** Tells the model the current time. */
@Component
class GetCurrentTimeTool implements CopilotTool<GetCurrentTimeTool.Input, String> {

    record Input(
            @JsonPropertyDescription(ToolTime.DESCRIPTION)
            @Size(max = ToolTime.MAX_LENGTH)
            @Pattern(groups = ToolChecks.Syntax.class, regexp = ToolTime.PATTERN) String timeZone) {}

    private static final CopilotToolDefinition DEFINITION = CopilotToolDefinition.builtIn("get_current_time",
            "Returns the current time in ISO 8601 with its UTC offset, in the given IANA time zone or in UTC.",
            CopilotToolDefinition.GENERAL);

    private final Clock clock;

    GetCurrentTimeTool(Clock clock) {
        this.clock = clock;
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
    public String execute(ToolContext context, Input input) {
        return ToolTime.format(clock.instant(), input.timeZone());
    }
}
