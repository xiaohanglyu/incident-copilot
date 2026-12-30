package dev.xiaohanglyu.incidentcopilot.knowledge.controller;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentDraftView;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentInput;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentSummary;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentView;
import dev.xiaohanglyu.incidentcopilot.knowledge.service.DocumentManagement;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import tools.jackson.databind.JsonNode;

/**
 * A project's documents and their drafts. Nothing is published yet, so only the users who
 * manage documents have anything to read.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/documents")
@PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'MANAGE_DOCUMENTS')")
class DocumentController {

    private final DocumentManagement documentManagement;

    DocumentController(DocumentManagement documentManagement) {
        this.documentManagement = documentManagement;
    }

    @GetMapping
    PageResponse<DocumentSummary> listDocuments(@PathVariable UUID projectId,
            @RequestParam Map<String, String> parameters) {
        PageQuery page = PageQuery.from(parameters, Set.of(DocumentInput.KNOWLEDGE_BASE_ID));
        UUID knowledgeBaseId = DocumentInput.knowledgeBaseFilter(parameters.get(DocumentInput.KNOWLEDGE_BASE_ID));
        return documentManagement.list(projectId, knowledgeBaseId, page);
    }

    @PostMapping
    ResponseEntity<DocumentView> createDocument(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @RequestBody JsonNode body) {
        DocumentView document = documentManagement.create(actor.userId(), projectId, DocumentInput.newDocument(body));
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{documentId}").buildAndExpand(document.id()).toUri()).body(document);
    }

    @GetMapping("/{documentId}")
    DocumentView getDocument(@PathVariable UUID projectId, @PathVariable UUID documentId) {
        return documentManagement.get(projectId, documentId);
    }

    @PatchMapping("/{documentId}")
    DocumentView updateDocument(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID projectId,
            @PathVariable UUID documentId, @RequestBody JsonNode body) {
        return documentManagement.update(actor.userId(), projectId, documentId, DocumentInput.settingsChange(body));
    }

    @DeleteMapping("/{documentId}")
    ResponseEntity<Void> deleteDocument(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID documentId) {
        documentManagement.delete(actor.userId(), projectId, documentId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{documentId}/draft")
    DocumentDraftView getDraft(@PathVariable UUID projectId, @PathVariable UUID documentId) {
        return documentManagement.getDraft(projectId, documentId);
    }

    @PutMapping("/{documentId}/draft")
    DocumentDraftView saveDraft(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID projectId,
            @PathVariable UUID documentId, @RequestBody JsonNode body) {
        return documentManagement.saveDraft(actor.userId(), projectId, documentId, DocumentInput.draftChange(body));
    }
}
