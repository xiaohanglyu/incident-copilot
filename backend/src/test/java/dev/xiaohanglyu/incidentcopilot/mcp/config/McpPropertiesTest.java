package dev.xiaohanglyu.incidentcopilot.mcp.config;

import java.time.Duration;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class McpPropertiesTest {

    private static final Duration SECOND = Duration.ofSeconds(1);

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"not base64!", "c2hvcnQ="})
    void refusesAKeyThatIsNot32BytesWithoutRepeatingIt(String key) {
        assertThatThrownBy(() -> new McpProperties(key, false)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("MCP_CREDENTIAL_ENCRYPTION_KEY")
                .satisfies(exception -> {
                    if (key != null && !key.isEmpty()) {
                        assertThat(exception.getMessage()).doesNotContain(key);
                    }
                });
    }

    @Test
    void hidesTheKeyInItsTextForm() {
        String key = Base64.getEncoder().encodeToString(new byte[32]);

        assertThat(new McpProperties(key, false).toString()).doesNotContain(key);
    }

    @Test
    void refusesTestLimitsThatMakeNoSense() {
        assertThatThrownBy(() -> new McpConnectionTestProperties(Duration.ZERO, SECOND, 2, SECOND))
                .hasMessageContaining("timeout");
        assertThatThrownBy(() -> new McpConnectionTestProperties(SECOND, SECOND.negated(), 2, SECOND))
                .hasMessageContaining("connect-timeout");
        assertThatThrownBy(() -> new McpConnectionTestProperties(SECOND, SECOND, -1, SECOND))
                .hasMessageContaining("max-retries");
        assertThatThrownBy(() -> new McpConnectionTestProperties(SECOND, SECOND, 0, null))
                .hasMessageContaining("initial-retry-delay");
    }
}
