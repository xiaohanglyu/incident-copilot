package dev.xiaohanglyu.incidentcopilot.model.controller;

import java.util.Map;
import java.util.Set;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.model.dto.ModelView;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelRegistry;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The read-only models of the registry. The permission is checked before the handler runs, so an unknown ID is a 404 only for
 * someone allowed to see the registry.
 */
@RestController
@RequestMapping("/api/v1/models")
@PreAuthorize(ModelController.MODEL_ADMIN)
class ModelController {

    static final String MODEL_ADMIN = "@accessGuard.hasPermission(authentication, 'MANAGE_MODEL_CONFIGURATION')";

    private static final String PROVIDER_FILTER = "providerId";

    private final ModelRegistry modelRegistry;

    ModelController(ModelRegistry modelRegistry) {
        this.modelRegistry = modelRegistry;
    }

    @GetMapping
    PageResponse<ModelView> listModels(@RequestParam Map<String, String> parameters) {
        PageQuery page = PageQuery.from(parameters, Set.of(PROVIDER_FILTER));
        String providerId = parameters.get(PROVIDER_FILTER);

        if (providerId != null && providerId.isBlank()) {
            throw ApiException.invalidRequest("providerId must not be blank.");
        }

        return modelRegistry.listModels(providerId, page);
    }

    @GetMapping("/{modelId}")
    ModelView getModel(@PathVariable String modelId) {
        return modelRegistry.getModel(modelId);
    }
}
