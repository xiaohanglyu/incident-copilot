package dev.xiaohanglyu.incidentcopilot.knowledge.service;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.exception.AccessErrors;
import dev.xiaohanglyu.incidentcopilot.access.repository.ProjectRepository;
import dev.xiaohanglyu.incidentcopilot.access.security.AccessGuard;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.KnowledgeBaseInput.NewKnowledgeBase;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.KnowledgeBaseInput.SettingsChange;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.KnowledgeBaseView;
import dev.xiaohanglyu.incidentcopilot.knowledge.exception.KnowledgeErrors;
import dev.xiaohanglyu.incidentcopilot.knowledge.repository.DocumentRepository;
import dev.xiaohanglyu.incidentcopilot.knowledge.repository.KnowledgeBaseRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logAfterCommit;
import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logStartAndCompletion;

/**
 * A project's knowledge bases. Writes hold the project's lock and recheck the actor inside
 * the transaction, so none of them acts on a role or project status that just changed.
 */
@Service
public class KnowledgeBaseManagement {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeBaseManagement.class);

    private final KnowledgeBaseRepository knowledgeBaseRepository;
    private final DocumentRepository documentRepository;
    private final ProjectRepository projectRepository;
    private final AccessGuard accessGuard;

    KnowledgeBaseManagement(KnowledgeBaseRepository knowledgeBaseRepository, DocumentRepository documentRepository,
            ProjectRepository projectRepository, AccessGuard accessGuard) {
        this.knowledgeBaseRepository = knowledgeBaseRepository;
        this.documentRepository = documentRepository;
        this.projectRepository = projectRepository;
        this.accessGuard = accessGuard;
    }

    @Transactional
    public KnowledgeBaseView create(UUID actorId, UUID projectId, NewKnowledgeBase knowledgeBase) {
        logStartAndCompletion(log, "Knowledge base creation", "actorId={} projectId={}", actorId, projectId);

        lockAndAuthorize(actorId, projectId);
        requireNameAvailable(projectId, knowledgeBase.name());

        KnowledgeBaseView created = knowledgeBaseRepository.insert(projectId, knowledgeBase, actorId);

        logAfterCommit(() -> log.info(
                "Knowledge base created: actorId={} projectId={} knowledgeBaseId={} revision={}",
                actorId, projectId, created.id(), created.revision()));

        return created;
    }

    /**
     * The project's bases. Only document managers have drafts counted.
     */
    public PageResponse<KnowledgeBaseView> list(UUID actorId, UUID projectId, PageQuery page) {
        projectRepository.find(projectId).orElseThrow(AccessErrors::projectNotFound);

        return canManageDocuments(actorId, projectId) ? knowledgeBaseRepository.list(projectId, page)
                : knowledgeBaseRepository.listForReader(projectId, page);
    }

    public KnowledgeBaseView get(UUID actorId, UUID projectId, UUID knowledgeBaseId) {
        return (canManageDocuments(actorId, projectId) ? knowledgeBaseRepository.find(projectId, knowledgeBaseId)
                : knowledgeBaseRepository.findForReader(projectId, knowledgeBaseId))
                .orElseThrow(KnowledgeErrors::knowledgeBaseNotFound);
    }

    /**
     * Renames the base, changes its description, or switches AI Retrieval. Its documents stay as they are.
     */
    @Transactional
    public KnowledgeBaseView update(UUID actorId, UUID projectId, UUID knowledgeBaseId, SettingsChange change) {
        logStartAndCompletion(log, "Knowledge base update", "actorId={} projectId={} knowledgeBaseId={}",
                actorId, projectId, knowledgeBaseId);

        lockAndAuthorize(actorId, projectId);
        KnowledgeBaseView knowledgeBase = requireKnowledgeBase(projectId, knowledgeBaseId);

        if (knowledgeBase.revision() != change.expectedRevision()) {
            throw KnowledgeErrors.staleKnowledgeBaseRevision();
        }

        String name = change.name() == null ? knowledgeBase.name() : change.name();
        String description = change.hasDescription() ? change.description() : knowledgeBase.description();
        boolean enabled = change.enabled() == null ? knowledgeBase.enabled() : change.enabled();
        requireNameAvailable(projectId, name, knowledgeBaseId);

        if (!knowledgeBaseRepository.update(projectId, knowledgeBaseId, change.expectedRevision(), name, description,
                enabled, actorId)) {
            throw KnowledgeErrors.staleKnowledgeBaseRevision();
        }

        KnowledgeBaseView updated = requireKnowledgeBase(projectId, knowledgeBaseId);
        logAfterCommit(() -> log.info(
                "Knowledge base updated: actorId={} projectId={} knowledgeBaseId={} revision={}",
                actorId, projectId, knowledgeBaseId, updated.revision()));

        return updated;
    }

    /**
     * Deletes the base and every document in it, or nothing.
     */
    @Transactional
    public void delete(UUID actorId, UUID projectId, UUID knowledgeBaseId) {
        logStartAndCompletion(log, "Knowledge base deletion", "actorId={} projectId={} knowledgeBaseId={}",
                actorId, projectId, knowledgeBaseId);

        lockAndAuthorize(actorId, projectId);

        if (!knowledgeBaseRepository.markDeleted(projectId, knowledgeBaseId, actorId)) {
            throw KnowledgeErrors.knowledgeBaseNotFound();
        }
        documentRepository.markAllDeleted(projectId, knowledgeBaseId, actorId);

        logAfterCommit(() -> log.info(
                "Knowledge base deleted: actorId={} projectId={} knowledgeBaseId={}",
                actorId, projectId, knowledgeBaseId));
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

    private KnowledgeBaseView requireKnowledgeBase(UUID projectId, UUID knowledgeBaseId) {
        return knowledgeBaseRepository.find(projectId, knowledgeBaseId)
                .orElseThrow(KnowledgeErrors::knowledgeBaseNotFound);
    }

    private void requireNameAvailable(UUID projectId, String name) {
        if (knowledgeBaseRepository.isNameTaken(projectId, name)) {
            throw KnowledgeErrors.knowledgeBaseNameExists();
        }
    }

    // The base being renamed may keep its own name.
    private void requireNameAvailable(UUID projectId, String name, UUID knowledgeBaseId) {
        if (knowledgeBaseRepository.isNameTakenByAnother(projectId, name, knowledgeBaseId)) {
            throw KnowledgeErrors.knowledgeBaseNameExists();
        }
    }
}
