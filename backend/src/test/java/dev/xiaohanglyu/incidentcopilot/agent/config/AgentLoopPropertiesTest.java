package dev.xiaohanglyu.incidentcopilot.agent.config;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class AgentLoopPropertiesTest {

    @EnableConfigurationProperties(AgentLoopProperties.class)
    static class Settings {
    }

    private final ApplicationContextRunner settings = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(Settings.class);

    @Test
    void usesTheDocumentedDefaults() {
        settings.run(context -> assertThat(context.getBean(AgentLoopProperties.class))
                .isEqualTo(new AgentLoopProperties(10, 15, 3, Duration.ofSeconds(120))));
    }

    @Test
    void readsEveryLimitFromTheEnvironment() {
        settings.withPropertyValues("AGENT_LOOP_MAX_DECISION_ROUNDS=2", "AGENT_LOOP_MAX_TOOL_CALLS=4",
                "AGENT_LOOP_MAX_CONSECUTIVE_TOOL_FAILURES=1", "AGENT_LOOP_TIMEOUT=30s")
                .run(context -> assertThat(context.getBean(AgentLoopProperties.class))
                        .isEqualTo(new AgentLoopProperties(2, 4, 1, Duration.ofSeconds(30))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"AGENT_LOOP_MAX_DECISION_ROUNDS=0", "AGENT_LOOP_MAX_DECISION_ROUNDS=-1",
            "AGENT_LOOP_MAX_TOOL_CALLS=0", "AGENT_LOOP_MAX_TOOL_CALLS=many",
            "AGENT_LOOP_MAX_CONSECUTIVE_TOOL_FAILURES=0", "AGENT_LOOP_TIMEOUT=0s", "AGENT_LOOP_TIMEOUT=-1s",
            "AGENT_LOOP_TIMEOUT=soon"})
    void preventsStartupForAnInvalidLimit(String setting) {
        settings.withPropertyValues(setting).run(context -> assertThat(context).hasFailed());
    }
}
