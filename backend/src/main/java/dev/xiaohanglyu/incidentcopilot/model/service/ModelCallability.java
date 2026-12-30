package dev.xiaohanglyu.incidentcopilot.model.service;

import java.util.List;

import dev.xiaohanglyu.incidentcopilot.model.client.ProviderChatModels;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelDefinition;
import dev.xiaohanglyu.incidentcopilot.model.exception.ModelErrors;
import org.springframework.stereotype.Service;

/**
 * Decides whether a configured model can be called: it is available, and the backend
 * supports its provider type. Contacts no provider, so a callable model may still fail to
 * answer.
 */
@Service
public class ModelCallability {

    private final ModelRegistry modelRegistry;
    private final ProviderChatModels providerChatModels;

    public ModelCallability(ModelRegistry modelRegistry, ProviderChatModels providerChatModels) {
        this.modelRegistry = modelRegistry;
        this.providerChatModels = providerChatModels;
    }

    public boolean isCallable(ModelDefinition model) {
        return model.isAvailable() && providerChatModels.isSupported(model);
    }

    /**
     * Refuses a model that cannot be called. No other model is ever chosen instead.
     */
    public void requireCallable(ModelDefinition model) {
        if (!isCallable(model)) {
            throw ModelErrors.modelUnavailable();
        }
    }

    /**
     * The models that can be called now, by ID.
     */
    public List<ModelDefinition> listCallableModels() {
        return modelRegistry.availableModels().stream().filter(this::isCallable).toList();
    }
}
