package dev.xiaohanglyu.incidentcopilot.model.controller;

import java.util.Map;
import java.util.Set;

import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.model.dto.ConnectionTestResult;
import dev.xiaohanglyu.incidentcopilot.model.dto.ProviderView;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelRegistry;
import dev.xiaohanglyu.incidentcopilot.model.service.ProviderConnectionTests;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The read-only model providers of the registry, and their connection tests. The permission is checked before the handler
 * runs, so an unknown ID is a 404 only for someone allowed to see the registry.
 */
@RestController
@RequestMapping("/api/v1/model-providers")
@PreAuthorize(ModelProviderController.MODEL_ADMIN)
class ModelProviderController {

    static final String MODEL_ADMIN = "@accessGuard.hasPermission(authentication, 'MANAGE_MODEL_CONFIGURATION')";

    private final ModelRegistry modelRegistry;
    private final ProviderConnectionTests providerConnectionTests;

    ModelProviderController(ModelRegistry modelRegistry, ProviderConnectionTests providerConnectionTests) {
        this.modelRegistry = modelRegistry;
        this.providerConnectionTests = providerConnectionTests;
    }

    @GetMapping
    PageResponse<ProviderView> listProviders(@RequestParam Map<String, String> parameters) {
        return modelRegistry.listProviders(PageQuery.from(parameters, Set.of()));
    }

    @GetMapping("/{providerId}")
    ProviderView getProvider(@PathVariable String providerId) {
        return modelRegistry.getProvider(providerId);
    }

    @PostMapping("/{providerId}/connection-tests")
    ConnectionTestResult testConnection(@PathVariable String providerId) {
        return providerConnectionTests.test(providerId);
    }
}
