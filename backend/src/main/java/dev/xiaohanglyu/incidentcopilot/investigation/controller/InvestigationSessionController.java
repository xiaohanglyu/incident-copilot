package dev.xiaohanglyu.incidentcopilot.investigation.controller;

import java.util.Map;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import dev.xiaohanglyu.incidentcopilot.chat.controller.ChatEventStream;
import dev.xiaohanglyu.incidentcopilot.common.filter.RequestId;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.investigation.dto.InvestigationMessageView;
import dev.xiaohanglyu.incidentcopilot.investigation.dto.InvestigationSessionView;
import dev.xiaohanglyu.incidentcopilot.investigation.service.InvestigationChat;
import dev.xiaohanglyu.incidentcopilot.investigation.service.InvestigationSessions;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelInvocationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;
import tools.jackson.databind.JsonNode;

/**
 * An incident's investigation sessions. {@link InvestigationChat} checks the actor's grants
 * on every call, because who may read or send depends on the incident's investigator.
 * The session is always resolved through both the project and the incident.
 *
 * <p>Both sends share their path with a streamed variant: {@code Accept: text/event-stream}
 * selects the stream, anything else the JSON reply. A Send rejected before the stream
 * starts gets the same JSON error either way.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/incidents/{incidentId}/investigation-sessions")
class InvestigationSessionController {

    private static final String SIGNED_IN = "isAuthenticated()";

    private final InvestigationChat investigationChat;
    private final InvestigationSessions investigationSessions;
    private final ModelInvocationProperties invocation;

    InvestigationSessionController(InvestigationChat investigationChat, InvestigationSessions investigationSessions,
            ModelInvocationProperties invocation) {
        this.investigationChat = investigationChat;
        this.investigationSessions = investigationSessions;
        this.invocation = invocation;
    }

    @PreAuthorize(SIGNED_IN)
    @GetMapping
    PageResponse<InvestigationSessionView> listSessions(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID incidentId, @RequestParam Map<String, String> parameters) {
        return investigationSessions.list(actor.userId(), projectId, incidentId, parameters);
    }

    @PreAuthorize(SIGNED_IN)
    @PostMapping
    ResponseEntity<InvestigationSessionView> createSession(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID incidentId, @RequestBody JsonNode body) {
        InvestigationSessionView created = investigationSessions.create(actor.userId(), projectId, incidentId, body);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PreAuthorize(SIGNED_IN)
    @GetMapping("/{sessionId}")
    InvestigationSessionView getSession(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID incidentId, @PathVariable UUID sessionId) {
        return investigationSessions.get(actor.userId(), projectId, incidentId, sessionId);
    }

    @PreAuthorize(SIGNED_IN)
    @PatchMapping("/{sessionId}")
    InvestigationSessionView updateSession(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID incidentId, @PathVariable UUID sessionId,
            @RequestBody JsonNode body) {
        return investigationSessions.update(actor.userId(), projectId, incidentId, sessionId, body);
    }

    @PreAuthorize(SIGNED_IN)
    @GetMapping("/default")
    ResponseEntity<InvestigationSessionView> getDefaultSession(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID incidentId) {
        return investigationChat.getDefaultSession(actor.userId(), projectId, incidentId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PreAuthorize(SIGNED_IN)
    @PostMapping(path = "/default/messages", produces = MediaType.APPLICATION_JSON_VALUE)
    InvestigationMessageView sendFirstMessage(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID incidentId, @RequestBody JsonNode body) {
        return investigationChat.sendFirstMessage(actor.userId(), projectId, incidentId, body);
    }

    @PreAuthorize(SIGNED_IN)
    @PostMapping(path = "/default/messages", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter streamFirstMessage(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID projectId,
            @PathVariable UUID incidentId, @RequestBody JsonNode body) {
        Flux<String> deltas = investigationChat.streamFirstMessage(actor.userId(), projectId, incidentId, body);
        return ChatEventStream.open(deltas, invocation.timeout(), RequestId.current());
    }

    @PreAuthorize(SIGNED_IN)
    @GetMapping("/{sessionId}/messages")
    PageResponse<InvestigationMessageView> listMessages(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID incidentId, @PathVariable UUID sessionId,
            @RequestParam Map<String, String> parameters) {
        return investigationChat.listMessages(actor.userId(), projectId, incidentId, sessionId, parameters);
    }

    @PreAuthorize(SIGNED_IN)
    @PostMapping(path = "/{sessionId}/messages", produces = MediaType.APPLICATION_JSON_VALUE)
    InvestigationMessageView sendMessage(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID incidentId, @PathVariable UUID sessionId,
            @RequestBody JsonNode body) {
        return investigationChat.sendMessage(actor.userId(), projectId, incidentId, sessionId, body);
    }

    @PreAuthorize(SIGNED_IN)
    @PostMapping(path = "/{sessionId}/messages", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter streamMessage(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID projectId,
            @PathVariable UUID incidentId, @PathVariable UUID sessionId, @RequestBody JsonNode body) {
        Flux<String> deltas = investigationChat.streamMessage(actor.userId(), projectId, incidentId, sessionId, body);
        return ChatEventStream.open(deltas, invocation.timeout(), RequestId.current());
    }
}
