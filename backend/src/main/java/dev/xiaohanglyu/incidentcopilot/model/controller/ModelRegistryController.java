package dev.xiaohanglyu.incidentcopilot.model.controller;

import java.util.Map;

import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.model.dto.ConnectionTestResult;
import dev.xiaohanglyu.incidentcopilot.model.dto.ModelView;
import dev.xiaohanglyu.incidentcopilot.model.dto.ProviderView;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelRegistry;
import dev.xiaohanglyu.incidentcopilot.model.service.ProviderConnectionTests;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The read-only model registry, and connection tests of its providers. The permission is checked before the handler runs, so
 * an unknown ID is a 404 only for someone allowed to see the registry.
 */
@RestController
class ModelRegistryController {

    private static final String MODEL_ADMIN = "@accessGuard.hasPermission(authentication, 'MANAGE_MODEL_CONFIGURATION')";

    private final ModelRegistry modelRegistry;
    private final ProviderConnectionTests providerConnectionTests;

    ModelRegistryController(ModelRegistry modelRegistry, ProviderConnectionTests providerConnectionTests) {
        this.modelRegistry = modelRegistry;
        this.providerConnectionTests = providerConnectionTests;
    }

    @GetMapping("/api/v1/model-providers")
    @PreAuthorize(MODEL_ADMIN)
    PageResponse<ProviderView> listProviders(@RequestParam Map<String, String> parameters) {
        return modelRegistry.listProviders(parameters);
    }

    @GetMapping("/api/v1/model-providers/{providerId}")
    @PreAuthorize(MODEL_ADMIN)
    ProviderView getProvider(@PathVariable String providerId) {
        return modelRegistry.getProvider(providerId);
    }

    @PostMapping("/api/v1/model-providers/{providerId}/connection-tests")
    @PreAuthorize(MODEL_ADMIN)
    ConnectionTestResult testConnection(@PathVariable String providerId) {
        return providerConnectionTests.test(providerId);
    }

    @GetMapping("/api/v1/models")
    @PreAuthorize(MODEL_ADMIN)
    PageResponse<ModelView> listModels(@RequestParam Map<String, String> parameters) {
        return modelRegistry.listModels(parameters);
    }

    @GetMapping("/api/v1/models/{modelId}")
    @PreAuthorize(MODEL_ADMIN)
    ModelView getModel(@PathVariable String modelId) {
        return modelRegistry.getModel(modelId);
    }
}
