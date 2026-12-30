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
import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logAfterCompletion;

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
        log.debug("Knowledge base creation started: actorId={} projectId={}", actorId, projectId);
        logAfterCompletion(outcome -> log.debug(
                "Knowledge base creation finished: actorId={} projectId={} outcome={}",
                actorId, projectId, outcome));

        lockForChange(actorId, projectId);
        requireNameAvailable(projectId, knowledgeBase.name(), null);

        UUID knowledgeBaseId = knowledgeBaseRepository.insert(projectId, knowledgeBase.name(),
                knowledgeBase.description(), knowledgeBase.enabled(), actorId);

        logAfterCommit(() -> log.info(
                "Knowledge base created: actorId={} projectId={} knowledgeBaseId={} revision={}",
                actorId, projectId, knowledgeBaseId, 1));

        return get(projectId, knowledgeBaseId);
    }

    public PageResponse<KnowledgeBaseView> list(UUID projectId, PageQuery page) {
        projectRepository.find(projectId).orElseThrow(AccessErrors::projectNotFound);

        return knowledgeBaseRepository.list(projectId, page);
    }

    public KnowledgeBaseView get(UUID projectId, UUID knowledgeBaseId) {
        return knowledgeBaseRepository.find(projectId, knowledgeBaseId)
                .orElseThrow(KnowledgeErrors::knowledgeBaseNotFound);
    }

    /** Renames the base, changes its description, or switches AI Retrieval. Its documents stay as they are. */
    @Transactional
    public KnowledgeBaseView update(UUID actorId, UUID projectId, UUID knowledgeBaseId, SettingsChange change) {
        log.debug("Knowledge base update started: actorId={} projectId={} knowledgeBaseId={}",
                actorId, projectId, knowledgeBaseId);
        logAfterCompletion(outcome -> log.debug(
                "Knowledge base update finished: actorId={} projectId={} knowledgeBaseId={} outcome={}",
                actorId, projectId, knowledgeBaseId, outcome));

        lockForChange(actorId, projectId);
        KnowledgeBaseView knowledgeBase = get(projectId, knowledgeBaseId);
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

        logAfterCommit(() -> log.info(
                "Knowledge base updated: actorId={} projectId={} knowledgeBaseId={} revision={}",
                actorId, projectId, knowledgeBaseId, change.expectedRevision() + 1));

        return get(projectId, knowledgeBaseId);
    }

    /** Deletes the base and every document in it, or nothing. */
    @Transactional
    public void delete(UUID actorId, UUID projectId, UUID knowledgeBaseId) {
        log.debug("Knowledge base deletion started: actorId={} projectId={} knowledgeBaseId={}",
                actorId, projectId, knowledgeBaseId);
        logAfterCompletion(outcome -> log.debug(
                "Knowledge base deletion finished: actorId={} projectId={} knowledgeBaseId={} outcome={}",
                actorId, projectId, knowledgeBaseId, outcome));

        lockForChange(actorId, projectId);
        if (!knowledgeBaseRepository.markDeleted(projectId, knowledgeBaseId, actorId)) {
            throw KnowledgeErrors.knowledgeBaseNotFound();
        }
        documentRepository.markAllDeleted(projectId, knowledgeBaseId, actorId);

        logAfterCommit(() -> log.info(
                "Knowledge base deleted: actorId={} projectId={} knowledgeBaseId={}",
                actorId, projectId, knowledgeBaseId));
    }

    private void lockForChange(UUID actorId, UUID projectId) {
        if (!knowledgeBaseRepository.lockProject(projectId)) {
            throw AccessErrors.projectNotFound();
        }
        accessGuard.require(actorId, Permission.MANAGE_DOCUMENTS, projectId);
    }

    private void requireNameAvailable(UUID projectId, String name, UUID knowledgeBaseId) {
        if (knowledgeBaseRepository.isNameTakenByAnother(projectId, name, knowledgeBaseId)) {
            throw KnowledgeErrors.knowledgeBaseNameExists();
        }
    }
}
