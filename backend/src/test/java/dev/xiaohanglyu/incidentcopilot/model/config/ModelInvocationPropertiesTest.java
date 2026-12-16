package dev.xiaohanglyu.incidentcopilot.model.config;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelInvocationPropertiesTest {

    private static final String TIMEOUT = "incident-copilot.ai.invocation.timeout";

    @Test
    void defaultsToTwoMinutes() {
        assertThat(bind(Map.of()).timeout()).isEqualTo(Duration.ofMinutes(2));
    }

    @Test
    void readsAConfiguredDeadline() {
        assertThat(bind(Map.of(TIMEOUT, "45s")).timeout()).isEqualTo(Duration.ofSeconds(45));
    }

    @Test
    void refusesADeadlineThatIsNotPositive() {
        for (String timeout : new String[] { "0s", "-5s" }) {
            assertThatThrownBy(() -> bind(Map.of(TIMEOUT, timeout))).as(timeout)
                    .isInstanceOf(BindException.class)
                    .hasRootCauseMessage(TIMEOUT + " must be a positive duration");
        }
    }

    private static ModelInvocationProperties bind(Map<String, String> properties) {
        Binder binder = new Binder(new MapConfigurationPropertySource(properties));
        return binder.bindOrCreate("incident-copilot.ai.invocation", ModelInvocationProperties.class);
    }
}
