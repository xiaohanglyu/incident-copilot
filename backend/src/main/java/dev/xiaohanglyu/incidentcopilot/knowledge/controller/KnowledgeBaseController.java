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

/** A project's knowledge bases, for the users who manage its documents. */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/knowledge-bases")
@PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'MANAGE_DOCUMENTS')")
class KnowledgeBaseController {

    private final KnowledgeBaseManagement knowledgeBaseManagement;

    KnowledgeBaseController(KnowledgeBaseManagement knowledgeBaseManagement) {
        this.knowledgeBaseManagement = knowledgeBaseManagement;
    }

    @GetMapping
    PageResponse<KnowledgeBaseView> listKnowledgeBases(@PathVariable UUID projectId,
            @RequestParam Map<String, String> parameters) {
        return knowledgeBaseManagement.list(projectId, PageQuery.from(parameters, Set.of()));
    }

    @PostMapping
    ResponseEntity<KnowledgeBaseView> createKnowledgeBase(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @RequestBody JsonNode body) {
        KnowledgeBaseView knowledgeBase = knowledgeBaseManagement.create(actor.userId(), projectId,
                KnowledgeBaseInput.newKnowledgeBase(body));
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{knowledgeBaseId}").buildAndExpand(knowledgeBase.id()).toUri()).body(knowledgeBase);
    }

    @GetMapping("/{knowledgeBaseId}")
    KnowledgeBaseView getKnowledgeBase(@PathVariable UUID projectId, @PathVariable UUID knowledgeBaseId) {
        return knowledgeBaseManagement.get(projectId, knowledgeBaseId);
    }

    @PatchMapping("/{knowledgeBaseId}")
    KnowledgeBaseView updateKnowledgeBase(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID knowledgeBaseId, @RequestBody JsonNode body) {
        return knowledgeBaseManagement.update(actor.userId(), projectId, knowledgeBaseId,
                KnowledgeBaseInput.settingsChange(body));
    }

    @DeleteMapping("/{knowledgeBaseId}")
    ResponseEntity<Void> deleteKnowledgeBase(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID knowledgeBaseId) {
        knowledgeBaseManagement.delete(actor.userId(), projectId, knowledgeBaseId);
        return ResponseEntity.noContent().build();
    }
}
