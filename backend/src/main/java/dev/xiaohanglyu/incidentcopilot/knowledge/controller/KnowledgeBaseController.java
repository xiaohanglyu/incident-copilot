package dev.xiaohanglyu.incidentcopilot.knowledge.controller;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.KnowledgeBaseInput;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.KnowledgeBaseView;
import dev.xiaohanglyu.incidentcopilot.knowledge.service.KnowledgeBaseManagement;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import tools.jackson.databind.JsonNode;

/**
 * A project's knowledge bases: read by everyone who reads its documents, changed by their managers.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/knowledge-bases")
class KnowledgeBaseController {

    private final KnowledgeBaseManagement knowledgeBaseManagement;

    KnowledgeBaseController(KnowledgeBaseManagement knowledgeBaseManagement) {
        this.knowledgeBaseManagement = knowledgeBaseManagement;
    }

    @GetMapping
    @PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'VIEW_DOCUMENTS')")
    PageResponse<KnowledgeBaseView> listKnowledgeBases(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @RequestParam Map<String, String> parameters) {
        return knowledgeBaseManagement.list(actor.userId(), projectId, PageQuery.from(parameters, Set.of()));
    }

    @PostMapping
    @PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'MANAGE_DOCUMENTS')")
    ResponseEntity<KnowledgeBaseView> createKnowledgeBase(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @RequestBody JsonNode body) {
        KnowledgeBaseView knowledgeBase = knowledgeBaseManagement.create(actor.userId(), projectId,
                KnowledgeBaseInput.newKnowledgeBase(body));
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{knowledgeBaseId}").buildAndExpand(knowledgeBase.id()).toUri()).body(knowledgeBase);
    }

    @GetMapping("/{knowledgeBaseId}")
    @PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'VIEW_DOCUMENTS')")
    KnowledgeBaseView getKnowledgeBase(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID knowledgeBaseId) {
        return knowledgeBaseManagement.get(actor.userId(), projectId, knowledgeBaseId);
    }

    @PatchMapping("/{knowledgeBaseId}")
    @PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'MANAGE_DOCUMENTS')")
    KnowledgeBaseView updateKnowledgeBase(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID knowledgeBaseId, @RequestBody JsonNode body) {
        return knowledgeBaseManagement.update(actor.userId(), projectId, knowledgeBaseId,
                KnowledgeBaseInput.settingsChange(body));
    }

    @DeleteMapping("/{knowledgeBaseId}")
    @PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'MANAGE_DOCUMENTS')")
    ResponseEntity<Void> deleteKnowledgeBase(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID knowledgeBaseId) {
        knowledgeBaseManagement.delete(actor.userId(), projectId, knowledgeBaseId);
        return ResponseEntity.noContent().build();
    }
}
