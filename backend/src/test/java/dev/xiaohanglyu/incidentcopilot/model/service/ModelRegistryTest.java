package dev.xiaohanglyu.incidentcopilot.model.service;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties.Model;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties.Provider;
import dev.xiaohanglyu.incidentcopilot.model.domain.CredentialStatus;
import dev.xiaohanglyu.incidentcopilot.model.dto.ModelView;
import dev.xiaohanglyu.incidentcopilot.model.dto.ProviderView;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelRegistryTest {

    private static final String KEY = "sk-synthetic-registry-key";

    private final ModelRegistry registry = new ModelRegistry(new ModelProperties(List.of(
            new Provider("zeta", "Zeta", "OPENAI_COMPATIBLE", "https://zeta.example.com/v1", KEY, true,
                    List.of(model("zeta-chat", "chat", true), model("alpha-chat", "chat", false))),
            new Provider("local", "Local", "OPENAI_COMPATIBLE", "http://localhost:11434/v1", null, true,
                    List.of(model("local-small", "small", true))),
            new Provider("missing", "Missing key", "OPENAI_COMPATIBLE", "https://missing.example.com/v1", "", true,
                    List.of(model("missing-chat", "chat", true))),
            new Provider("off", "Off", "OPENAI_COMPATIBLE", "https://off.example.com/v1", KEY, false,
                    List.of(model("off-chat", "chat", true))),
            new Provider("empty", "Empty", "OPENAI_COMPATIBLE", "https://empty.example.com/v1", null, true, List.of()))));

    @Test
    void listsEveryProviderSortedById() {
        PageResponse<ProviderView> page = registry.listProviders(Map.of());

        assertThat(page.content()).extracting(ProviderView::id).containsExactly("empty", "local", "missing", "off", "zeta");
        assertThat(page.totalElements()).isEqualTo(5);
        assertThat(page.size()).isEqualTo(10);
    }

    @Test
    void describesEachProvidersCredentialsAndAvailability() {
        assertThat(registry.getProvider("zeta")).isEqualTo(
                new ProviderView("zeta", "Zeta", "OPENAI_COMPATIBLE", true, CredentialStatus.CONFIGURED, true));
        assertThat(registry.getProvider("local").credentialStatus()).isEqualTo(CredentialStatus.NOT_REQUIRED);
        assertThat(registry.getProvider("local").available()).isTrue();
        assertThat(registry.getProvider("missing").credentialStatus()).isEqualTo(CredentialStatus.MISSING);
        assertThat(registry.getProvider("missing").available()).isFalse();
        assertThat(registry.getProvider("off").credentialStatus()).isEqualTo(CredentialStatus.CONFIGURED);
        assertThat(registry.getProvider("off").available()).isFalse();
    }

    @Test
    void listsEveryModelSortedByIdWithItsAvailability() {
        List<ModelView> models = registry.listModels(Map.of()).content();

        assertThat(models).extracting(ModelView::id)
                .containsExactly("alpha-chat", "local-small", "missing-chat", "off-chat", "zeta-chat");
        assertThat(models).extracting(ModelView::available).containsExactly(false, true, false, false, true);
        assertThat(models).extracting(ModelView::enabled).containsExactly(false, true, true, true, true);
    }

    @Test
    void filtersModelsByProviderBeforePaging() {
        PageResponse<ModelView> page = registry.listModels(Map.of("providerId", "zeta", "size", "1", "page", "1"));

        assertThat(page.content()).extracting(ModelView::id).containsExactly("zeta-chat");
        assertThat(page.totalElements()).isEqualTo(2);
        assertThat(page.totalPages()).isEqualTo(2);
    }

    @Test
    void returnsAnEmptyPageForAProviderWithoutModelsOrAnUnknownProvider() {
        assertThat(registry.listModels(Map.of("providerId", "empty")).content()).isEmpty();
        assertThat(registry.listModels(Map.of("providerId", "nobody")).totalElements()).isZero();
    }

    @Test
    void returnsTheModelDetailsWithItsProviderId() {
        assertThat(registry.getModel("zeta-chat")).isEqualTo(
                new ModelView("zeta-chat", "zeta", "chat", "zeta-chat display", 131072, 8192, "example-tokenizer", true,
                        true));
    }

    @Test
    void reportsUnknownIdsAsNotFound() {
        assertThatThrownBy(() -> registry.getProvider("nobody")).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.code()).isEqualTo("MODEL_PROVIDER_NOT_FOUND"));
        assertThatThrownBy(() -> registry.getModel("nobody")).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.code()).isEqualTo("MODEL_NOT_FOUND"));
    }

    @Test
    void rejectsInvalidPagingAndUnknownFilters() {
        assertInvalid(() -> registry.listModels(Map.of("size", "101")));
        assertInvalid(() -> registry.listModels(Map.of("page", "-1")));
        assertInvalid(() -> registry.listModels(Map.of("providerId", " ")));
        assertInvalid(() -> registry.listProviders(Map.of("providerId", "zeta")));
        assertInvalid(() -> registry.listProviders(Map.of("size", "0")));
    }

    @Test
    void returnsAnEmptyRegistryForAnEmptyConfiguration() {
        ModelRegistry empty = new ModelRegistry(new ModelProperties(null));

        assertThat(empty.listProviders(Map.of()).content()).isEmpty();
        assertThat(empty.listModels(Map.of()).totalPages()).isZero();
    }

    @Test
    void pagesUpToTheMaximumSize() {
        List<Model> many = IntStream.range(0, 150).mapToObj(index -> model("m-%03d".formatted(index), "n", true)).toList();
        ModelRegistry large = new ModelRegistry(new ModelProperties(List.of(
                new Provider("p", "P", "OPENAI_COMPATIBLE", "https://p.example.com", null, true, many))));

        PageResponse<ModelView> last = large.listModels(Map.of("size", "100", "page", "1"));

        assertThat(last.content()).hasSize(50);
        assertThat(last.content().getFirst().id()).isEqualTo("m-100");
        assertThat(large.listModels(Map.of("page", "99")).content()).isEmpty();
    }

    private static void assertInvalid(Runnable request) {
        assertThatThrownBy(request::run).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.code()).isEqualTo(ApiException.INVALID_REQUEST));
    }

    private static Model model(String id, String name, boolean enabled) {
        return new Model(id, name, id + " display", 131072, 8192, "example-tokenizer", enabled);
    }
}
