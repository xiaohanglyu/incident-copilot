package dev.xiaohanglyu.incidentcopilot.chat.service;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.service.ProjectAdministration;
import dev.xiaohanglyu.incidentcopilot.chat.dto.ChatMessageRequest;
import dev.xiaohanglyu.incidentcopilot.chat.dto.ChatModelView;
import dev.xiaohanglyu.incidentcopilot.chat.dto.ChatReply;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelCall;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelDefinition;
import dev.xiaohanglyu.incidentcopilot.model.exception.ModelErrors;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelCallability;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelInvoker;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelRegistry;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import tools.jackson.databind.JsonNode;

/**
 * Project Chat: one prompt to one model, inside a project the caller may use.
 *
 * <p>The controller has already checked access, so here the project exists only to be
 * found, and the model is checked against the registry on every send. Nothing is stored:
 * the model gets the prompt and nothing else, and the reply goes back to the caller.
 */
@Service
public class ProjectChat {

    private final ProjectAdministration projectAdministration;
    private final ModelRegistry modelRegistry;
    private final ModelCallability modelCallability;
    private final ModelInvoker modelInvoker;

    ProjectChat(ProjectAdministration projectAdministration, ModelRegistry modelRegistry,
            ModelCallability modelCallability, ModelInvoker modelInvoker) {
        this.projectAdministration = projectAdministration;
        this.modelRegistry = modelRegistry;
        this.modelCallability = modelCallability;
        this.modelInvoker = modelInvoker;
    }

    /**
     * The models that can be called now, by ID. Contacts no provider. An unknown project
     * is a 404 here even when the caller has already checked it, so no caller can skip it.
     */
    public PageResponse<ChatModelView> listModels(UUID projectId, PageQuery page) {
        projectAdministration.find(projectId);

        return PageResponse.slice(modelCallability.listCallableModels().stream()
                .map(ChatModelView::from)
                .toList(), page);
    }

    /**
     * Checks the request and the model, in that order, before anything reaches a
     * provider. An unknown model is 404; one that is disabled, without its key, or of
     * an unsupported type is 409. No other model is ever chosen instead.
     */
    public ModelCall prepareCall(UUID projectId, UUID userId, JsonNode body) {
        projectAdministration.find(projectId);
        ChatMessageRequest request = ChatMessageRequest.from(body);

        ModelDefinition model = modelRegistry.findModel(request.modelId()).orElseThrow(ModelErrors::modelNotFound);
        modelCallability.requireCallable(model);

        return new ModelCall(model, request.prompt(), projectId, userId);
    }

    public ChatReply reply(ModelCall call) {
        return new ChatReply(modelInvoker.complete(call));
    }

    public Flux<String> stream(ModelCall call) {
        return modelInvoker.stream(call);
    }
}
