package dev.xiaohanglyu.incidentcopilot.knowledge.service;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.exception.AccessErrors;
import dev.xiaohanglyu.incidentcopilot.access.security.AccessGuard;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentContent;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentDraftView;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentVersionSummary;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentVersionView;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentView;
import dev.xiaohanglyu.incidentcopilot.knowledge.exception.KnowledgeErrors;
import dev.xiaohanglyu.incidentcopilot.knowledge.repository.DocumentDraftRepository;
import dev.xiaohanglyu.incidentcopilot.knowledge.repository.DocumentRepository;
import dev.xiaohanglyu.incidentcopilot.knowledge.repository.DocumentVersionRepository;
import dev.xiaohanglyu.incidentcopilot.knowledge.repository.KnowledgeBaseRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logAfterCommit;
import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logStartAndCompletion;

/**
 * Publishes documents and keeps their version history. Every publication, a rollback
 * included, adds the next version and makes it current, so an existing version never changes.
 *
 * <p>Writes hold the project's lock, like every other knowledge write.
 */
@Service
public class DocumentPublication {

    private static final Logger log = LoggerFactory.getLogger(DocumentPublication.class);

    private final DocumentManagement documentManagement;
    private final DocumentRepository documentRepository;
    private final DocumentDraftRepository draftRepository;
    private final DocumentVersionRepository versionRepository;
    private final KnowledgeBaseRepository knowledgeBaseRepository;
    private final AccessGuard accessGuard;

    DocumentPublication(DocumentManagement documentManagement, DocumentRepository documentRepository,
            DocumentDraftRepository draftRepository, DocumentVersionRepository versionRepository,
            KnowledgeBaseRepository knowledgeBaseRepository, AccessGuard accessGuard) {
        this.documentManagement = documentManagement;
        this.documentRepository = documentRepository;
        this.draftRepository = draftRepository;
        this.versionRepository = versionRepository;
        this.knowledgeBaseRepository = knowledgeBaseRepository;
        this.accessGuard = accessGuard;
    }

    /**
     * Publishes the draft and clears it, unless someone changed it after the actor read it.
     */
    @Transactional
    public DocumentVersionView publish(UUID actorId, UUID projectId, UUID documentId, long expectedDraftRevision) {
        logStartAndCompletion(log, "Document publication", "actorId={} projectId={} documentId={}",
                actorId, projectId, documentId);

        lockAndAuthorize(actorId, projectId);
        requireDocument(projectId, documentId);
        DocumentDraftView draft = draftRepository.find(projectId, documentId)
                .orElseThrow(KnowledgeErrors::draftAlreadyPublished);

        if (draft.revision() != expectedDraftRevision) {
            throw KnowledgeErrors.staleDraftRevision();
        }

        DocumentContent content = new DocumentContent(draft.title(), draft.description(), draft.type(), draft.tags(),
                draft.body());
        DocumentVersionView published = versionRepository.insert(projectId, documentId, content, draft.revision(),
                actorId);
        documentRepository.changeCurrentVersion(projectId, documentId, published.id(), actorId);
        draftRepository.delete(projectId, documentId);

        logAfterCommit(() -> log.info(
                "Document published: actorId={} projectId={} documentId={} versionId={} versionNumber={}",
                actorId, projectId, documentId, published.id(), published.versionNumber()));
        return published;
    }

    /**
     * Publishes an earlier version's content again as the next version.
     */
    @Transactional
    public DocumentVersionView rollBack(UUID actorId, UUID projectId, UUID documentId, UUID versionId,
            long expectedRevision) {
        logStartAndCompletion(log, "Document rollback", "actorId={} projectId={} documentId={} versionId={}",
                actorId, projectId, documentId, versionId);

        lockAndAuthorize(actorId, projectId);
        DocumentView document = requireDocument(projectId, documentId);
        DocumentVersionView earlier = requireVersion(projectId, documentId, versionId);

        if (document.hasDraft()) {
            throw KnowledgeErrors.draftExists();
        }

        if (document.revision() != expectedRevision) {
            throw KnowledgeErrors.staleDocumentRevision();
        }

        if (documentRepository.isTitleTakenByAnother(document.knowledgeBaseId(), earlier.title(), documentId)) {
            throw KnowledgeErrors.documentTitleExists();
        }

        DocumentContent content = new DocumentContent(earlier.title(), earlier.description(), earlier.type(),
                earlier.tags(), earlier.body());
        // One further than the current version, so an editor opened before the rollback is stale.
        long draftRevision = documentManagement.getDraft(projectId, documentId).revision() + 1;
        DocumentVersionView published = versionRepository.insert(projectId, documentId, content, draftRevision,
                actorId);
        documentRepository.changeCurrentVersion(projectId, documentId, published.id(), actorId);

        logAfterCommit(() -> log.info(
                "Document rolled back: actorId={} projectId={} documentId={} fromVersionId={} versionId={} "
                        + "versionNumber={}",
                actorId, projectId, documentId, versionId, published.id(), published.versionNumber()));
        return published;
    }

    /**
     * The history of a document the actor can read. A draft that was never published has none.
     */
    public PageResponse<DocumentVersionSummary> listVersions(UUID actorId, UUID projectId, UUID documentId,
            PageQuery page) {
        documentManagement.get(actorId, projectId, documentId);

        return versionRepository.list(projectId, documentId, page);
    }

    public DocumentVersionView getVersion(UUID actorId, UUID projectId, UUID documentId, UUID versionId) {
        documentManagement.get(actorId, projectId, documentId);

        return requireVersion(projectId, documentId, versionId);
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

    private DocumentVersionView requireVersion(UUID projectId, UUID documentId, UUID versionId) {
        return versionRepository.find(projectId, documentId, versionId)
                .orElseThrow(KnowledgeErrors::documentVersionNotFound);
    }
}
