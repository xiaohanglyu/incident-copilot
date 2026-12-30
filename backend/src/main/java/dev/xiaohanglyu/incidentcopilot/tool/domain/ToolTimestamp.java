package dev.xiaohanglyu.incidentcopilot.tool.domain;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.regex.Pattern;

import com.fasterxml.jackson.annotation.JsonCreator;
import tools.jackson.databind.JsonNode;

/**
 * Unix seconds and offset timestamps represent the same instant.
 */
public record ToolTimestamp(Instant instant) {
    public static final Pattern OFFSET = Pattern.compile(
            "^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}(:[0-9]{2}([.][0-9]{1,9})?)?(Z|[+-][0-9]{2}:[0-9]{2})$");

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ToolTimestamp parse(JsonNode value) {
        if (value.isIntegralNumber()) {
            return new ToolTimestamp(Instant.ofEpochSecond(value.bigIntegerValue().longValueExact()));
        }

        if (value.isString() && OFFSET.matcher(value.asString()).matches()) {
            return new ToolTimestamp(OffsetDateTime.parse(value.asString()).toInstant());
        }
        throw new IllegalArgumentException("Expected Unix seconds or a timestamp with an offset");
    }
}
