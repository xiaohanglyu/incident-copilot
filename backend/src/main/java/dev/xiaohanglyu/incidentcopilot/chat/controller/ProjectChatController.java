package dev.xiaohanglyu.incidentcopilot.chat.controller;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.service.ProjectAdministration;
import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import dev.xiaohanglyu.incidentcopilot.chat.dto.ChatModelView;
import dev.xiaohanglyu.incidentcopilot.chat.dto.ChatReply;
import dev.xiaohanglyu.incidentcopilot.chat.service.ProjectChat;
import dev.xiaohanglyu.incidentcopilot.common.filter.RequestId;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelInvocationProperties;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelCall;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.JsonNode;

/**
 * Project Chat. Any member of an active project, and any admin, may list the callable
 * models and send a prompt; a disabled project refuses everyone. The user comes from the
 * session and the project from the authorized path, never from the body.
 *
 * <p>Both sends share one path. {@code Accept: text/event-stream} selects the stream;
 * anything else, including no {@code Accept} or {@code *}{@code /*}, gets the JSON reply
 * (Spring breaks the tie between equally specific types alphabetically, and
 * {@code application/json} sorts first).
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@PreAuthorize("@accessGuard.hasActiveProjectPermission(authentication, #projectId, 'VIEW_PROJECT')")
class ProjectChatController {

    private static final String MESSAGES = "/chat/messages";

    private final ProjectChat projectChat;
    private final ProjectAdministration projectAdministration;
    private final ModelInvocationProperties invocation;

    ProjectChatController(ProjectChat projectChat, ProjectAdministration projectAdministration,
            ModelInvocationProperties invocation) {
        this.projectChat = projectChat;
        this.projectAdministration = projectAdministration;
        this.invocation = invocation;
    }

    @GetMapping("/models")
    PageResponse<ChatModelView> listModels(@PathVariable UUID projectId, @RequestParam Map<String, String> parameters) {
        // An admin passes authorization even for a missing project, and has always been
        // told it is missing before being told the query is wrong. The query can only be
        // parsed here, so the project is looked up first; ProjectChat looks it up again
        // because it must not trust its callers to have done so.
        projectAdministration.find(projectId);
        PageQuery page = PageQuery.from(parameters, Set.of());

        return projectChat.listModels(projectId, page);
    }

    @PostMapping(path = MESSAGES, produces = MediaType.APPLICATION_JSON_VALUE)
    ChatReply sendMessage(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID projectId,
            @RequestBody JsonNode body) {
        ModelCall call = projectChat.prepareCall(projectId, actor.userId(), body);
        return projectChat.reply(call);
    }

    @PostMapping(path = MESSAGES, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter streamMessage(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID projectId,
            @RequestBody JsonNode body) {
        ModelCall call = projectChat.prepareCall(projectId, actor.userId(), body);
        return ChatEventStream.open(projectChat.stream(call), invocation.timeout(), RequestId.current());
    }
}
