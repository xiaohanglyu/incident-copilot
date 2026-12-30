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
import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logStartAndCompletion;

/**
 * Documents and their drafts. Readers get published content only, which
 * {@link DocumentPublication} publishes. A document's settings and its draft have separate
 * revisions, so moving a document never makes someone's unsaved edit stale.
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

    /**
     * Creates a document written in the editor, with its first draft.
     */
    @Transactional
    public DocumentView create(UUID actorId, UUID projectId, NewDocument document) {
        logStartAndCompletion(log, "Document creation", "actorId={} projectId={} knowledgeBaseId={}",
                actorId, projectId, document.knowledgeBaseId());

        lockAndAuthorize(actorId, projectId);
        requireKnowledgeBase(projectId, document.knowledgeBaseId());
        requireTitleAvailable(document.knowledgeBaseId(), document.content().title());

        UUID documentId = documentRepository.insert(projectId, document.knowledgeBaseId(), DocumentSource.MANUAL,
                actorId);
        draftRepository.insert(projectId, documentId, document.content(), actorId);

        DocumentView created = requireDocument(projectId, documentId);
        logAfterCommit(() -> log.info(
                "Document created: actorId={} projectId={} knowledgeBaseId={} documentId={} revision={}",
                actorId, projectId, created.knowledgeBaseId(), documentId, created.revision()));

        return created;
    }

    /**
     * The project's documents, or one base's when a base is named.
     */
    public PageResponse<DocumentSummary> list(UUID actorId, UUID projectId, UUID knowledgeBaseId, PageQuery page) {
        projectRepository.find(projectId).orElseThrow(AccessErrors::projectNotFound);

        if (knowledgeBaseId != null) {
            requireKnowledgeBase(projectId, knowledgeBaseId);
        }

        return canManageDocuments(actorId, projectId) ? documentRepository.list(projectId, knowledgeBaseId, page)
                : documentRepository.listPublished(projectId, knowledgeBaseId, page);
    }

    /**
     * The document with its current version's content, or for managers its draft's until it is published.
     */
    public DocumentView get(UUID actorId, UUID projectId, UUID documentId) {
        return (canManageDocuments(actorId, projectId) ? documentRepository.find(projectId, documentId)
                : documentRepository.findPublished(projectId, documentId))
                .orElseThrow(KnowledgeErrors::documentNotFound);
    }

    /**
     * Moves the document to another base of the project, switches AI Retrieval, or both.
     */
    @Transactional
    public DocumentView update(UUID actorId, UUID projectId, UUID documentId, SettingsChange change) {
        logStartAndCompletion(log, "Document update", "actorId={} projectId={} documentId={}",
                actorId, projectId, documentId);

        lockAndAuthorize(actorId, projectId);
        DocumentView document = requireDocument(projectId, documentId);

        if (document.revision() != change.expectedRevision()) {
            throw KnowledgeErrors.staleDocumentRevision();
        }

        UUID knowledgeBaseId = document.knowledgeBaseId();

        if (change.knowledgeBaseId() != null) {
            knowledgeBaseId = change.knowledgeBaseId();
            requireKnowledgeBase(projectId, knowledgeBaseId);
            // A published document holds two titles while its draft renames it.
            requireTitleAvailable(knowledgeBaseId, document.title(), documentId);
            requireTitleAvailable(knowledgeBaseId, getDraft(projectId, documentId).title(), documentId);
        }
        boolean enabled = change.enabled() == null ? document.enabled() : change.enabled();

        if (!documentRepository.update(projectId, documentId, change.expectedRevision(), knowledgeBaseId, enabled,
                actorId)) {
            throw KnowledgeErrors.staleDocumentRevision();
        }

        DocumentView updated = requireDocument(projectId, documentId);
        logAfterCommit(() -> log.info(
                "Document updated: actorId={} projectId={} knowledgeBaseId={} documentId={} revision={}",
                actorId, projectId, updated.knowledgeBaseId(), documentId, updated.revision()));

        return updated;
    }

    @Transactional
    public void delete(UUID actorId, UUID projectId, UUID documentId) {
        logStartAndCompletion(log, "Document deletion", "actorId={} projectId={} documentId={}",
                actorId, projectId, documentId);

        lockAndAuthorize(actorId, projectId);

        if (!documentRepository.markDeleted(projectId, documentId, actorId)) {
            throw KnowledgeErrors.documentNotFound();
        }

        logAfterCommit(() -> log.info(
                "Document deleted: actorId={} projectId={} documentId={}",
                actorId, projectId, documentId));
    }

    /**
     * The working copy, or the current version's content for the next one to start from.
     */
    public DocumentDraftView getDraft(UUID projectId, UUID documentId) {
        return draftRepository.find(projectId, documentId)
                .or(() -> draftRepository.findStartingPoint(projectId, documentId))
                .orElseThrow(KnowledgeErrors::documentNotFound);
    }

    /**
     * Replaces the working copy, or starts one beside the current version, unless someone
     * changed it after the actor read it.
     */
    @Transactional
    public DocumentDraftView saveDraft(UUID actorId, UUID projectId, UUID documentId, DraftChange change) {
        logStartAndCompletion(log, "Document draft save", "actorId={} projectId={} documentId={}",
                actorId, projectId, documentId);

        lockAndAuthorize(actorId, projectId);
        DocumentView document = requireDocument(projectId, documentId);

        if (getDraft(projectId, documentId).revision() != change.expectedRevision()) {
            throw KnowledgeErrors.staleDraftRevision();
        }
        requireTitleAvailable(document.knowledgeBaseId(), change.content().title(), documentId);

        if (!document.hasDraft()) {
            draftRepository.insertAfter(projectId, documentId, change.expectedRevision(), change.content(), actorId);
        } else if (!draftRepository.update(projectId, documentId, change.expectedRevision(), change.content(),
                actorId)) {
            throw KnowledgeErrors.staleDraftRevision();
        }

        DocumentDraftView saved = getDraft(projectId, documentId);
        logAfterCommit(() -> log.info(
                "Document draft saved: actorId={} projectId={} knowledgeBaseId={} documentId={} revision={}",
                actorId, projectId, document.knowledgeBaseId(), documentId, saved.revision()));

        return saved;
    }

    private boolean canManageDocuments(UUID actorId, UUID projectId) {
        return accessGuard.isAllowed(actorId, Permission.MANAGE_DOCUMENTS, projectId);
    }

    private void lockAndAuthorize(UUID actorId, UUID projectId) {
        if (!knowledgeBaseRepository.lockProject(projectId)) {
            throw AccessErrors.projectNotFound();
        }
        accessGuard.require(actorId, Permission.MANAGE_DOCUMENTS, projectId);
    }

    private DocumentView requireDocument(UUID projectId, UUID documentId) {
        return documentRepository.find(projectId, documentId).orElseThrow(KnowledgeErrors::documentNotFound);
    }

    private void requireKnowledgeBase(UUID projectId, UUID knowledgeBaseId) {
        if (knowledgeBaseRepository.find(projectId, knowledgeBaseId).isEmpty()) {
            throw KnowledgeErrors.knowledgeBaseNotFound();
        }
    }

    private void requireTitleAvailable(UUID knowledgeBaseId, String title) {
        if (documentRepository.isTitleTaken(knowledgeBaseId, title)) {
            throw KnowledgeErrors.documentTitleExists();
        }
    }

    // The document being saved or moved may keep its own title.
    private void requireTitleAvailable(UUID knowledgeBaseId, String title, UUID documentId) {
        if (documentRepository.isTitleTakenByAnother(knowledgeBaseId, title, documentId)) {
            throw KnowledgeErrors.documentTitleExists();
        }
    }
}
