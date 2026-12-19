package dev.xiaohanglyu.incidentcopilot.tool.builtin;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolChecks;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolContext;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolTimestamp;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Component;

/** Converts between Unix seconds and ISO 8601 timestamps. */
@Component
class ConvertTimestampTool implements CopilotTool<ConvertTimestampTool.Input, ConvertTimestampTool.Timestamp> {

    record Input(
            @JsonPropertyDescription("Unix seconds, such as 1767225600, or ISO 8601 with an offset, "
                    + "such as 2026-01-01T00:00:00Z.")
            @NotNull ToolTimestamp timestamp,
            @JsonPropertyDescription(ToolTime.DESCRIPTION)
            @Size(max = ToolTime.MAX_LENGTH)
            @Pattern(groups = ToolChecks.Syntax.class, regexp = ToolTime.PATTERN) String timeZone) {}

    private static final CopilotToolDefinition DEFINITION = CopilotToolDefinition.builtIn("convert_timestamp",
            "Converts a timestamp given as integer Unix seconds or as ISO 8601 with an offset. Returns the same "
                    + "instant in Unix seconds and in ISO 8601 with the offset of the given IANA time zone, or UTC.",
            CopilotToolDefinition.GENERAL);

    record Timestamp(long unixSeconds, String iso8601) {}

    @Override
    public Class<Input> inputType() {
        return Input.class;
    }

    @Override
    public CopilotToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public ConvertTimestampTool.Timestamp execute(ToolContext context, Input input) {
        Instant instant = input.timestamp().instant();
        return new Timestamp(instant.getEpochSecond(), ToolTime.format(instant, input.timeZone()));
    }
}
