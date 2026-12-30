package dev.xiaohanglyu.incidentcopilot.knowledge.controller;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentInput;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentVersionSummary;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentVersionView;
import dev.xiaohanglyu.incidentcopilot.knowledge.service.DocumentPublication;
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
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import tools.jackson.databind.JsonNode;

/**
 * A document's publications: its history for readers, publishing and rolling back for managers.
 */
@RestController
@RequestMapping(DocumentVersionController.PATH)
class DocumentVersionController {

    static final String PATH = "/api/v1/projects/{projectId}/documents/{documentId}/versions";

    private final DocumentPublication documentPublication;

    DocumentVersionController(DocumentPublication documentPublication) {
        this.documentPublication = documentPublication;
    }

    @GetMapping
    @PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'VIEW_DOCUMENTS')")
    PageResponse<DocumentVersionSummary> listVersions(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID documentId,
            @RequestParam Map<String, String> parameters) {
        return documentPublication.listVersions(actor.userId(), projectId, documentId,
                PageQuery.from(parameters, Set.of()));
    }

    @PostMapping
    @PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'MANAGE_DOCUMENTS')")
    ResponseEntity<DocumentVersionView> publishDraft(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID documentId, @RequestBody JsonNode body) {
        return created(projectId, documentPublication.publish(actor.userId(), projectId, documentId,
                DocumentInput.expectedRevision(body)));
    }

    @GetMapping("/{versionId}")
    @PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'VIEW_DOCUMENTS')")
    DocumentVersionView getVersion(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID projectId,
            @PathVariable UUID documentId, @PathVariable UUID versionId) {
        return documentPublication.getVersion(actor.userId(), projectId, documentId, versionId);
    }

    @PostMapping("/{versionId}/rollback")
    @PreAuthorize("@accessGuard.hasProjectPermission(authentication, #projectId, 'MANAGE_DOCUMENTS')")
    ResponseEntity<DocumentVersionView> rollBack(@AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable UUID projectId, @PathVariable UUID documentId, @PathVariable UUID versionId,
            @RequestBody JsonNode body) {
        return created(projectId, documentPublication.rollBack(actor.userId(), projectId, documentId, versionId,
                DocumentInput.expectedRevision(body)));
    }

    private static ResponseEntity<DocumentVersionView> created(UUID projectId, DocumentVersionView version) {
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentContextPath()
                .path(PATH + "/{versionId}")
                .buildAndExpand(projectId, version.documentId(), version.id()).toUri()).body(version);
    }
}
