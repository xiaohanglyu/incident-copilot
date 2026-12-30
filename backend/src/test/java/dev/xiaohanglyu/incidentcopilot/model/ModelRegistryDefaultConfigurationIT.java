package dev.xiaohanglyu.incidentcopilot.model;

import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.model.domain.CredentialStatus;
import dev.xiaohanglyu.incidentcopilot.model.dto.ModelView;
import dev.xiaohanglyu.incidentcopilot.model.dto.ProviderView;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelRegistry;
import dev.xiaohanglyu.incidentcopilot.support.SharedSessionContainers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The packaged models.yml, imported by application.yml, starts without any environment variable.
 */
@SpringBootTest
@ActiveProfiles("test")
@ImportTestcontainers(SharedSessionContainers.class)
class ModelRegistryDefaultConfigurationIT {

    @Autowired
    private ConfigurableEnvironment environment;

    @Autowired
    private ModelRegistry modelRegistry;

    @Test
    void importsModelsYmlWithTheLocalLlamaServer() {
        assertThat(environment.getPropertySources().stream().map(PropertySource::getName))
                .anySatisfy(name -> assertThat(name).contains("models.yml"));

        assertThat(modelRegistry.listProviders(new PageQuery(0, 10)).content()).containsExactly(
                new ProviderView("local-llama", "Local llama.cpp", "OPENAI_COMPATIBLE", true,
                        CredentialStatus.NOT_REQUIRED, true));
        assertThat(modelRegistry.listModels(null, new PageQuery(0, 10)).content()).containsExactly(
                new ModelView("local-gemma-4-26b", "local-llama", "gemma-4-26b-q4_k_m.gguf", "Gemma 4 26B (Q4_K_M)",
                        131072, 8192, "gemma-4", true, true));
    }
}
