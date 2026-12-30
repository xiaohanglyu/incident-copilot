package dev.xiaohanglyu.incidentcopilot.model.config;

import java.io.PrintWriter;
import java.io.StringWriter;

import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.model.domain.CredentialStatus;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Binding models.yml-style settings at startup, as Spring does.
 */
@ExtendWith(OutputCaptureExtension.class)
class ModelPropertiesTest {

    private static final String KEY = "sk-synthetic-context-key";
    private static final String P = "incident-copilot.ai.providers[0].";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class,
                    ValidationAutoConfiguration.class))
            .withUserConfiguration(RegistryConfiguration.class);

    @Test
    void startsWithAnEmptyRegistryWhenNothingIsConfigured() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(ModelProperties.class).providers()).isEmpty();
            assertThat(context.getBean(ModelRegistry.class).listModels(null, new PageQuery(0, 10)).content()).isEmpty();
        });
    }

    @Test
    void bindsProvidersAndModelsWithEnabledByDefault() {
        contextRunner.withPropertyValues(validProvider()).run(context -> {
            assertThat(context).hasNotFailed();
            ModelProperties.Provider provider = context.getBean(ModelProperties.class).providers().getFirst();
            assertThat(provider.enabled()).isTrue();
            assertThat(provider.models().getFirst().enabled()).isTrue();
            assertThat(provider.models().getFirst().contextWindow()).isEqualTo(131072);
            assertThat(context.getBean(ModelRegistry.class).getProvider("primary").credentialStatus())
                    .isEqualTo(CredentialStatus.CONFIGURED);
        });
    }

    @Test
    void distinguishesAnOmittedKeyFromAnEmptyOne() {
        contextRunner.withPropertyValues(keyless("keyless", 0)).withPropertyValues(keyless("empty", 1))
                .withPropertyValues("incident-copilot.ai.providers[1].api-key=${UNSET_MODEL_KEY_FOR_TEST:}")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    ModelRegistry registry = context.getBean(ModelRegistry.class);
                    assertThat(registry.getProvider("keyless").credentialStatus()).isEqualTo(CredentialStatus.NOT_REQUIRED);
                    assertThat(registry.getProvider("keyless").available()).isTrue();
                    assertThat(registry.getProvider("empty").credentialStatus()).isEqualTo(CredentialStatus.MISSING);
                    assertThat(registry.getProvider("empty").available()).isFalse();
                });
    }

    @Test
    void readsDisabledFlags() {
        contextRunner.withPropertyValues(validProvider()).withPropertyValues(P + "enabled=false",
                P + "models[0].enabled=false").run(context -> {
                    ModelRegistry registry = context.getBean(ModelRegistry.class);
                    assertThat(registry.getProvider("primary").enabled()).isFalse();
                    assertThat(registry.getModel("primary-chat").enabled()).isFalse();
                    assertThat(registry.getModel("primary-chat").available()).isFalse();
                });
    }

    @Test
    void keepsOneRegistryForTheLifeOfTheContext() {
        contextRunner.withPropertyValues(validProvider()).run(context -> {
            ModelRegistry registry = context.getBean(ModelRegistry.class);
            assertThat(context.getBean(ModelRegistry.class)).isSameAs(registry);
            assertThat(registry.getModel("primary-chat")).isEqualTo(registry.getModel("primary-chat"));
        });
    }

    @Test
    void showsAChangedConfigurationAfterARestart() {
        contextRunner.withPropertyValues(validProvider()).run(
                context -> assertThat(context.getBean(ModelRegistry.class).getModel("primary-chat").maxOutputTokens())
                        .isEqualTo(8192));

        contextRunner.withPropertyValues(validProvider()).withPropertyValues(P + "models[0].max-output-tokens=4096").run(
                context -> assertThat(context.getBean(ModelRegistry.class).getModel("primary-chat").maxOutputTokens())
                        .isEqualTo(4096));
    }

    @Test
    void failsStartupOnInvalidDefinitionsNamingTheSettingButNotTheKey() {
        contextRunner.withPropertyValues(validProvider()).withPropertyValues(
                P + "base-url=https://user:" + KEY + "@models.example.com/v1",
                P + "models[0].max-output-tokens=131073",
                "incident-copilot.ai.providers[1].id=primary",
                "incident-copilot.ai.providers[1].name=Copy",
                "incident-copilot.ai.providers[1].type=OPENAI_COMPATIBLE",
                "incident-copilot.ai.providers[1].base-url=http://localhost:11434").run(context -> {
                    assertThat(context).hasFailed();

                    String failure = stackTrace(context.getStartupFailure());
                    assertThat(failure).contains(P + "base-url: must not contain credentials",
                            P + "models[0].max-output-tokens: must not exceed context-window",
                            "incident-copilot.ai.providers[1].id: must be unique");
                    assertThat(failure).doesNotContain(KEY);
                });
    }

    @Test
    void printsTheStartupFailureWithoutTheKey(CapturedOutput output) {
        SpringApplication application = new SpringApplication(StandaloneConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);

        assertThatThrownBy(() -> application.run("--spring.main.banner-mode=off", "--" + P + "id=primary",
                "--" + P + "name=Primary", "--" + P + "type=OPENAI_COMPATIBLE",
                "--" + P + "base-url=http://models.example.com/v1", "--" + P + "api-key=" + KEY)).isNotNull();

        assertThat(output.getAll()).contains(P + "base-url: must use https when the provider has an api-key");
        assertThat(output.getAll()).doesNotContain(KEY);
    }

    private static String[] validProvider() {
        return new String[] { P + "id=primary", P + "name=Primary", P + "type=OPENAI_COMPATIBLE",
                P + "base-url=https://models.example.com/v1", P + "api-key=" + KEY, P + "models[0].id=primary-chat",
                P + "models[0].name=example-chat", P + "models[0].display-name=Example Chat",
                P + "models[0].context-window=131072", P + "models[0].max-output-tokens=8192",
                P + "models[0].tokenizer=example-tokenizer" };
    }

    private static String[] keyless(String id, int index) {
        String prefix = "incident-copilot.ai.providers[" + index + "].";
        return new String[] { prefix + "id=" + id, prefix + "name=" + id, prefix + "type=OPENAI_COMPATIBLE",
                prefix + "base-url=https://" + id + ".example.com/v1" };
    }

    private static String stackTrace(Throwable failure) {
        StringWriter text = new StringWriter();
        failure.printStackTrace(new PrintWriter(text));
        return text.toString();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(ModelProperties.class)
    @Import(ModelRegistry.class)
    static class RegistryConfiguration {
    }

    @Configuration(proxyBeanMethods = false)
    @Import({ RegistryConfiguration.class, ConfigurationPropertiesAutoConfiguration.class,
            ValidationAutoConfiguration.class })
    static class StandaloneConfiguration {
    }
}
