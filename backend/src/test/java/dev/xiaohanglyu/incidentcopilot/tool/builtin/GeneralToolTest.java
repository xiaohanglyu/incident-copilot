package dev.xiaohanglyu.incidentcopilot.tool.builtin;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolTimestamp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GeneralToolTest {

    @Test
    void usesTheServerClockAndDaylightSavingRules() {
        var clock = Clock.fixed(Instant.parse("2026-07-01T12:00:00Z"), ZoneOffset.UTC);
        var time = new GetCurrentTimeTool(clock);
        assertThat(time.execute(null, new GetCurrentTimeTool.Input("America/Vancouver")))
                .isEqualTo("2026-07-01T05:00:00-07:00");
        var timestamp = new ConvertTimestampTool().execute(null,
                new ConvertTimestampTool.Input(new ToolTimestamp(Instant.EPOCH), null));
        assertThat(timestamp.unixSeconds()).isZero();
        assertThat(timestamp.iso8601()).isEqualTo("1970-01-01T00:00:00Z");
    }

    @Test
    void respectsArithmeticPrecedenceSignsDecimalPrecisionAndNestingLimit() {
        assertThat(new Arithmetic("2 + 3 * 4").evaluate()).isEqualByComparingTo("14");
        assertThat(new Arithmetic("(2 + 3) * 4").evaluate()).isEqualByComparingTo("20");
        assertThat(new Arithmetic("-0.1 - .2 / (+2)").evaluate()).isEqualByComparingTo("-0.2");
        assertThat(new Arithmetic("(".repeat(32) + "1" + ")".repeat(32)).evaluate()).isEqualByComparingTo("1");
        assertThatThrownBy(() -> new Arithmetic("(".repeat(33) + "1" + ")".repeat(33)).evaluate())
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1 2", "1+", "2(2)", "1..0", "(1", "1)", "()", "1**2"})
    void rejectsMalformedArithmetic(String expression) {
        assertThatThrownBy(() -> new Arithmetic(expression).evaluate()).isInstanceOf(IllegalArgumentException.class);
    }
}
