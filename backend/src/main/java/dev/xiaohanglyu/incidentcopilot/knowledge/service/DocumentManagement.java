package dev.xiaohanglyu.incidentcopilot.knowledge.service;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.exception.AccessErrors;
import dev.xiaohanglyu.incidentcopilot.access.repository.ProjectRepository;
import dev.xiaohanglyu.incidentcopilot.access.security.AccessGuard;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentSource;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentDraftView;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentInput.DraftChange;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentInput.NewDocument;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentInput.SettingsChange;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentSummary;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentView;
import dev.xiaohanglyu.incidentcopilot.knowledge.exception.KnowledgeErrors;
import dev.xiaohanglyu.incidentcopilot.knowledge.repository.DocumentDraftRepository;
import dev.xiaohanglyu.incidentcopilot.knowledge.repository.DocumentRepository;
import dev.xiaohanglyu.incidentcopilot.knowledge.repository.KnowledgeBaseRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logAfterCommit;
import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logAfterCompletion;

/**
 * Documents and their drafts. A document's settings and its draft have separate revisions,
 * so moving a document never makes someone's unsaved edit stale.
 *
 * <p>Writes hold the project's lock, which keeps titles unique within a base: the title and
 * the base are in different tables, so no index can.
 */
@Service
public class DocumentManagement {

    private static final Logger log = LoggerFactory.getLogger(DocumentManagement.class);

    private final DocumentRepository documentRepository;
    private final DocumentDraftRepository draftRepository;
    private final KnowledgeBaseRepository knowledgeBaseRepository;
    private final ProjectRepository projectRepository;
    private final AccessGuard accessGuard;

    DocumentManagement(DocumentRepository documentRepository, DocumentDraftRepository draftRepository,
            KnowledgeBaseRepository knowledgeBaseRepository, ProjectRepository projectRepository,
            AccessGuard accessGuard) {
        this.documentRepository = documentRepository;
        this.draftRepository = draftRepository;
        this.knowledgeBaseRepository = knowledgeBaseRepository;
        this.projectRepository = projectRepository;
        this.accessGuard = accessGuard;
    }

    /** Creates a document written in the editor, with its first draft. */
    @Transactional
    public DocumentView create(UUID actorId, UUID projectId, NewDocument document) {
        log.debug("Document creation started: actorId={} projectId={} knowledgeBaseId={}",
                actorId, projectId, document.knowledgeBaseId());
        logAfterCompletion(outcome -> log.debug(
                "Document creation finished: actorId={} projectId={} knowledgeBaseId={} outcome={}",
                actorId, projectId, document.knowledgeBaseId(), outcome));

        lockForChange(actorId, projectId);
        requireKnowledgeBase(projectId, document.knowledgeBaseId());
        requireTitleAvailable(document.knowledgeBaseId(), document.content().title(), null);

        UUID documentId = documentRepository.insert(projectId, document.knowledgeBaseId(), DocumentSource.MANUAL,
                actorId);
        draftRepository.insert(projectId, documentId, document.content(), actorId);

        logAfterCommit(() -> log.info(
                "Document created: actorId={} projectId={} knowledgeBaseId={} documentId={} revision={}",
                actorId, projectId, document.knowledgeBaseId(), documentId, 1));

        return get(projectId, documentId);
    }

    /** The project's documents, or one base's when a base is named. */
    public PageResponse<DocumentSummary> list(UUID projectId, UUID knowledgeBaseId, PageQuery page) {
        projectRepository.find(projectId).orElseThrow(AccessErrors::projectNotFound);
        if (knowledgeBaseId != null) {
            requireKnowledgeBase(projectId, knowledgeBaseId);
        }

        return documentRepository.list(projectId, knowledgeBaseId, page);
    }

    public DocumentView get(UUID projectId, UUID documentId) {
        return documentRepository.find(projectId, documentId).orElseThrow(KnowledgeErrors::documentNotFound);
    }

    /** Moves the document to another base of the project, switches AI Retrieval, or both. */
    @Transactional
    public DocumentView update(UUID actorId, UUID projectId, UUID documentId, SettingsChange change) {
        log.debug("Document update started: actorId={} projectId={} documentId={}", actorId, projectId, documentId);
        logAfterCompletion(outcome -> log.debug(
                "Document update finished: actorId={} projectId={} documentId={} outcome={}",
                actorId, projectId, documentId, outcome));

        lockForChange(actorId, projectId);
        DocumentView document = get(projectId, documentId);
        if (document.revision() != change.expectedRevision()) {
            throw KnowledgeErrors.staleDocumentRevision();
        }

        UUID knowledgeBaseId = document.knowledgeBaseId();
        if (change.knowledgeBaseId() != null) {
            knowledgeBaseId = change.knowledgeBaseId();
            requireKnowledgeBase(projectId, knowledgeBaseId);
            requireTitleAvailable(knowledgeBaseId, document.title(), documentId);
        }
        boolean enabled = change.enabled() == null ? document.enabled() : change.enabled();

        if (!documentRepository.update(projectId, documentId, change.expectedRevision(), knowledgeBaseId, enabled,
                actorId)) {
            throw KnowledgeErrors.staleDocumentRevision();
        }

        DocumentView updated = get(projectId, documentId);
        logAfterCommit(() -> log.info(
                "Document updated: actorId={} projectId={} knowledgeBaseId={} documentId={} revision={}",
                actorId, projectId, updated.knowledgeBaseId(), documentId, updated.revision()));

        return updated;
    }

    @Transactional
    public void delete(UUID actorId, UUID projectId, UUID documentId) {
        log.debug("Document deletion started: actorId={} projectId={} documentId={}", actorId, projectId, documentId);
        logAfterCompletion(outcome -> log.debug(
                "Document deletion finished: actorId={} projectId={} documentId={} outcome={}",
                actorId, projectId, documentId, outcome));

        lockForChange(actorId, projectId);
        if (!documentRepository.markDeleted(projectId, documentId, actorId)) {
            throw KnowledgeErrors.documentNotFound();
        }

        logAfterCommit(() -> log.info(
                "Document deleted: actorId={} projectId={} documentId={}",
                actorId, projectId, documentId));
    }

    public DocumentDraftView getDraft(UUID projectId, UUID documentId) {
        return draftRepository.find(projectId, documentId).orElseThrow(KnowledgeErrors::documentNotFound);
    }

    /** Replaces the working copy, unless someone saved it after the actor read it. */
    @Transactional
    public DocumentDraftView saveDraft(UUID actorId, UUID projectId, UUID documentId, DraftChange change) {
        log.debug("Document draft save started: actorId={} projectId={} documentId={}",
                actorId, projectId, documentId);
        logAfterCompletion(outcome -> log.debug(
                "Document draft save finished: actorId={} projectId={} documentId={} outcome={}",
                actorId, projectId, documentId, outcome));

        lockForChange(actorId, projectId);
        DocumentView document = get(projectId, documentId);
        if (getDraft(projectId, documentId).revision() != change.expectedRevision()) {
            throw KnowledgeErrors.staleDraftRevision();
        }
        requireTitleAvailable(document.knowledgeBaseId(), change.content().title(), documentId);

        if (!draftRepository.update(projectId, documentId, change.expectedRevision(), change.content(), actorId)) {
            throw KnowledgeErrors.staleDraftRevision();
        }

        logAfterCommit(() -> log.info(
                "Document draft saved: actorId={} projectId={} knowledgeBaseId={} documentId={} revision={}",
                actorId, projectId, document.knowledgeBaseId(), documentId, change.expectedRevision() + 1));

        return getDraft(projectId, documentId);
    }

    private void lockForChange(UUID actorId, UUID projectId) {
        if (!knowledgeBaseRepository.lockProject(projectId)) {
            throw AccessErrors.projectNotFound();
        }
        accessGuard.require(actorId, Permission.MANAGE_DOCUMENTS, projectId);
    }

    private void requireKnowledgeBase(UUID projectId, UUID knowledgeBaseId) {
        if (knowledgeBaseRepository.find(projectId, knowledgeBaseId).isEmpty()) {
            throw KnowledgeErrors.knowledgeBaseNotFound();
        }
    }

    private void requireTitleAvailable(UUID knowledgeBaseId, String title, UUID documentId) {
        if (draftRepository.isTitleTakenByAnother(knowledgeBaseId, title, documentId)) {
            throw KnowledgeErrors.documentTitleExists();
        }
    }
}
