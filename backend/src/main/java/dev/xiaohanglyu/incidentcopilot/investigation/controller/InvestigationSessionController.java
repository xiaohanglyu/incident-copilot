package dev.xiaohanglyu.incidentcopilot.investigation.controller;

import java.util.Map;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.investigation.dto.InvestigationMessageView;
import dev.xiaohanglyu.incidentcopilot.investigation.dto.InvestigationSessionView;
import dev.xiaohanglyu.incidentcopilot.investigation.service.InvestigationChat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * An incident's investigation sessions. {@link InvestigationChat} checks the actor's grants
 * on every call, because who may read or send depends on the incident's investigator.
 * The session is always resolved through both the project and the incident.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/incidents/{incidentId}/investigation-sessions")
class InvestigationSessionController {

    private static final String SIGNED_IN = "isAuthenticated()";

    private final InvestigationChat investigationChat;

    InvestigationSessionController(InvestigationChat investigationChat) {
        this.investigationChat = investigationChat;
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
    @PostMapping("/default/messages")
    InvestigationMessageView sendFirstMessage(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID incidentId, @RequestBody JsonNode body) {
        return investigationChat.sendFirstMessage(actor.userId(), projectId, incidentId, body);
    }

    @PreAuthorize(SIGNED_IN)
    @GetMapping("/{sessionId}/messages")
    PageResponse<InvestigationMessageView> listMessages(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID incidentId, @PathVariable UUID sessionId,
            @RequestParam Map<String, String> parameters) {
        return investigationChat.listMessages(actor.userId(), projectId, incidentId, sessionId, parameters);
    }

    @PreAuthorize(SIGNED_IN)
    @PostMapping("/{sessionId}/messages")
    InvestigationMessageView sendMessage(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID incidentId, @PathVariable UUID sessionId,
            @RequestBody JsonNode body) {
        return investigationChat.sendMessage(actor.userId(), projectId, incidentId, sessionId, body);
    }
}
