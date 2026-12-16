package dev.xiaohanglyu.incidentcopilot.model.service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties;
import dev.xiaohanglyu.incidentcopilot.model.domain.CredentialStatus;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelDefinition;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelProvider;
import dev.xiaohanglyu.incidentcopilot.model.dto.ModelView;
import dev.xiaohanglyu.incidentcopilot.model.dto.ProviderView;
import dev.xiaohanglyu.incidentcopilot.model.exception.ModelErrors;
import org.springframework.stereotype.Service;

/**
 * The configured providers and models, built once from {@link ModelProperties} and kept
 * in memory. Nothing here reads files or contacts a provider; a configuration change
 * takes effect when the application restarts.
 */
@Service
public class ModelRegistry {

    private static final String PROVIDER_FILTER = "providerId";

    private final List<ModelProvider> providers;
    private final List<ModelDefinition> models;
    private final Map<String, ModelProvider> providersById;
    private final Map<String, ModelDefinition> modelsById;

    public ModelRegistry(ModelProperties properties) {
        providers = properties.providers().stream()
                .map(provider -> new ModelProvider(provider.id(), provider.name(), provider.type(), provider.enabled(),
                        CredentialStatus.of(provider.apiKey())))
                .sorted(Comparator.comparing(ModelProvider::id))
                .toList();
        providersById = providers.stream().collect(Collectors.toUnmodifiableMap(ModelProvider::id, Function.identity()));

        models = properties.providers().stream()
                .flatMap(provider -> provider.models().stream()
                        .map(model -> new ModelDefinition(model.id(), providersById.get(provider.id()), model.name(),
                                model.displayName(), model.contextWindow(), model.maxOutputTokens(), model.tokenizer(),
                                model.enabled())))
                .sorted(Comparator.comparing(ModelDefinition::id))
                .toList();
        modelsById = models.stream().collect(Collectors.toUnmodifiableMap(ModelDefinition::id, Function.identity()));
    }

    /** All providers, enabled or not, by ID. */
    public PageResponse<ProviderView> listProviders(Map<String, String> parameters) {
        PageQuery query = PageQuery.from(parameters, Set.of());
        return PageResponse.slice(providers.stream().map(ProviderView::from).toList(), query);
    }

    public ProviderView getProvider(String providerId) {
        return findProvider(providerId).map(ProviderView::from).orElseThrow(ModelErrors::providerNotFound);
    }

    /** The provider's models, enabled or not, by ID. */
    public List<ModelDefinition> modelsOf(String providerId) {
        return models.stream().filter(model -> model.provider().id().equals(providerId)).toList();
    }

    /** All models, enabled or not, by ID; only one provider's with {@code providerId}. */
    public PageResponse<ModelView> listModels(Map<String, String> parameters) {
        PageQuery query = PageQuery.from(parameters, Set.of(PROVIDER_FILTER));
        String providerId = parameters.get(PROVIDER_FILTER);
        if (providerId != null && providerId.isBlank()) {
            throw ApiException.invalidRequest("providerId must not be blank.");
        }

        List<ModelView> matching = models.stream()
                .filter(model -> providerId == null || model.provider().id().equals(providerId))
                .map(ModelView::from)
                .toList();
        return PageResponse.slice(matching, query);
    }

    public ModelView getModel(String modelId) {
        return findModel(modelId).map(ModelView::from).orElseThrow(ModelErrors::modelNotFound);
    }

    /** The models that can be called now, by ID. Checked against the configuration only. */
    public List<ModelDefinition> availableModels() {
        return models.stream().filter(ModelDefinition::isAvailable).toList();
    }

    public Optional<ModelProvider> findProvider(String providerId) {
        return Optional.ofNullable(providersById.get(providerId));
    }

    public Optional<ModelDefinition> findModel(String modelId) {
        return Optional.ofNullable(modelsById.get(modelId));
    }
}
