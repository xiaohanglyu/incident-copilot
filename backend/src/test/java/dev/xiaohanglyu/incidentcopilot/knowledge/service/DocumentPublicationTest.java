package dev.xiaohanglyu.incidentcopilot.knowledge.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.security.AccessGuard;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentContent;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentSource;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentStatus;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentType;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentDraftView;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentVersionView;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentView;
import dev.xiaohanglyu.incidentcopilot.knowledge.exception.KnowledgeErrors;
import dev.xiaohanglyu.incidentcopilot.knowledge.repository.DocumentDraftRepository;
import dev.xiaohanglyu.incidentcopilot.knowledge.repository.DocumentRepository;
import dev.xiaohanglyu.incidentcopilot.knowledge.repository.DocumentVersionRepository;
import dev.xiaohanglyu.incidentcopilot.knowledge.repository.KnowledgeBaseRepository;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The rules for publishing a draft and rolling back to an earlier version. */
class DocumentPublicationTest {

    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID PROJECT = UUID.randomUUID();
    private static final UUID BASE = UUID.randomUUID();
    private static final UUID DOCUMENT = UUID.randomUUID();
    private static final UUID EARLIER = UUID.randomUUID();
    private static final UUID PUBLISHED = UUID.randomUUID();
    private static final DocumentContent EARLIER_CONTENT = new DocumentContent("Failover", "First", DocumentType.RUNBOOK,
            List.of("database"), "# One");
    private static final DocumentContent DRAFT_CONTENT = new DocumentContent("Switchover", null, DocumentType.GENERAL,
            List.of(), "# Two");

    private final DocumentManagement documentManagement = mock(DocumentManagement.class);
    private final DocumentRepository documentRepository = mock(DocumentRepository.class);
    private final DocumentDraftRepository draftRepository = mock(DocumentDraftRepository.class);
    private final DocumentVersionRepository versionRepository = mock(DocumentVersionRepository.class);
    private final KnowledgeBaseRepository knowledgeBaseRepository = mock(KnowledgeBaseRepository.class);
    private final AccessGuard accessGuard = mock(AccessGuard.class);
    private final DocumentPublication documentPublication = new DocumentPublication(documentManagement,
            documentRepository, draftRepository, versionRepository, knowledgeBaseRepository, accessGuard);

    @BeforeEach
    void beginTransactionWithAPublishedDocumentAtRevisionTwoWithoutADraft() {
        TransactionSynchronizationManager.initSynchronization();
        when(knowledgeBaseRepository.lockProject(PROJECT)).thenReturn(true);
        when(documentRepository.find(PROJECT, DOCUMENT)).thenReturn(Optional.of(document(false)));
        when(draftRepository.find(PROJECT, DOCUMENT)).thenReturn(Optional.empty());
        when(documentManagement.getDraft(PROJECT, DOCUMENT)).thenReturn(draft(8));
        when(versionRepository.find(PROJECT, DOCUMENT, EARLIER))
                .thenReturn(Optional.of(version(EARLIER, 1, EARLIER_CONTENT)));
        when(versionRepository.insert(any(), any(), any(), anyLong(), any()))
                .thenReturn(version(PUBLISHED, 3, EARLIER_CONTENT));
    }

    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void publishesTheDraftAndClearsIt() {
        when(draftRepository.find(PROJECT, DOCUMENT)).thenReturn(Optional.of(draft(5)));

        DocumentVersionView published = documentPublication.publish(ACTOR, PROJECT, DOCUMENT, 5);

        assertThat(published.id()).isEqualTo(PUBLISHED);
        verify(versionRepository).insert(PROJECT, DOCUMENT, DRAFT_CONTENT, 5, ACTOR);
        verify(documentRepository).changeCurrentVersion(PROJECT, DOCUMENT, PUBLISHED, ACTOR);
        verify(draftRepository).delete(PROJECT, DOCUMENT);
    }

    @Test
    void refusesToPublishAStaleDraftOrNone() {
        assertRefused("DOCUMENT_DRAFT_REVISION_CONFLICT",
                () -> documentPublication.publish(ACTOR, PROJECT, DOCUMENT, 8));
        when(draftRepository.find(PROJECT, DOCUMENT)).thenReturn(Optional.of(draft(5)));
        assertRefused("DOCUMENT_DRAFT_REVISION_CONFLICT",
                () -> documentPublication.publish(ACTOR, PROJECT, DOCUMENT, 4));

        assertNothingPublished();
    }

    @Test
    void rollsBackByPublishingTheEarlierContentAgain() {
        documentPublication.rollBack(ACTOR, PROJECT, DOCUMENT, EARLIER, 2);

        verify(versionRepository).insert(PROJECT, DOCUMENT, EARLIER_CONTENT, 9, ACTOR);
        verify(documentRepository).changeCurrentVersion(PROJECT, DOCUMENT, PUBLISHED, ACTOR);
    }

    @Test
    void refusesARollbackThatWouldLoseADraft() {
        when(documentRepository.find(PROJECT, DOCUMENT)).thenReturn(Optional.of(document(true)));

        assertRefused("DOCUMENT_DRAFT_EXISTS",
                () -> documentPublication.rollBack(ACTOR, PROJECT, DOCUMENT, EARLIER, 2));

        assertNothingPublished();
        verify(draftRepository, never()).delete(any(), any());
    }

    @Test
    void refusesAStaleRollbackAndOneToATitleInUse() {
        assertRefused("DOCUMENT_REVISION_CONFLICT",
                () -> documentPublication.rollBack(ACTOR, PROJECT, DOCUMENT, EARLIER, 1));
        when(documentRepository.isTitleTakenByAnother(BASE, "Failover", DOCUMENT)).thenReturn(true);
        assertRefused("DOCUMENT_TITLE_ALREADY_EXISTS",
                () -> documentPublication.rollBack(ACTOR, PROJECT, DOCUMENT, EARLIER, 2));

        assertNothingPublished();
    }

    @Test
    void reportsAnUnknownVersionDocumentOrProject() {
        UUID unknown = UUID.randomUUID();

        assertRefused("DOCUMENT_VERSION_NOT_FOUND",
                () -> documentPublication.rollBack(ACTOR, PROJECT, DOCUMENT, unknown, 2));
        assertRefused("DOCUMENT_VERSION_NOT_FOUND",
                () -> documentPublication.getVersion(ACTOR, PROJECT, DOCUMENT, unknown));
        assertRefused("DOCUMENT_NOT_FOUND", () -> documentPublication.publish(ACTOR, PROJECT, unknown, 5));
        assertRefused("PROJECT_NOT_FOUND", () -> documentPublication.publish(ACTOR, unknown, DOCUMENT, 5));
    }

    @Test
    void hidesTheVersionsOfADocumentTheActorCannotRead() {
        when(documentManagement.get(ACTOR, PROJECT, DOCUMENT)).thenThrow(KnowledgeErrors.documentNotFound());

        assertRefused("DOCUMENT_NOT_FOUND",
                () -> documentPublication.getVersion(ACTOR, PROJECT, DOCUMENT, EARLIER));
        assertRefused("DOCUMENT_NOT_FOUND",
                () -> documentPublication.listVersions(ACTOR, PROJECT, DOCUMENT, new PageQuery(0, 10)));
    }

    @Test
    void refusesAnActorWhoLostThePermissionWhileWaiting() {
        doThrow(new AccessDeniedException("Not allowed")).when(accessGuard)
                .require(ACTOR, Permission.MANAGE_DOCUMENTS, PROJECT);

        assertThatThrownBy(() -> documentPublication.publish(ACTOR, PROJECT, DOCUMENT, 5))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> documentPublication.rollBack(ACTOR, PROJECT, DOCUMENT, EARLIER, 2))
                .isInstanceOf(AccessDeniedException.class);

        assertNothingPublished();
    }

    private void assertNothingPublished() {
        verify(versionRepository, never()).insert(any(), any(), any(), anyLong(), any());
        verify(documentRepository, never()).changeCurrentVersion(any(), any(), any(), any());
    }

    private static DocumentView document(boolean hasDraft) {
        return new DocumentView(DOCUMENT, PROJECT, BASE, DocumentSource.MANUAL, DocumentStatus.PUBLISHED, true, 2,
                UUID.randomUUID(), 2L, hasDraft, "Switchover", null, DocumentType.GENERAL, List.of(), "# Two", null,
                null, null, null);
    }

    private static DocumentDraftView draft(long revision) {
        return new DocumentDraftView(DOCUMENT, DRAFT_CONTENT.title(), DRAFT_CONTENT.description(),
                DRAFT_CONTENT.type(), DRAFT_CONTENT.tags(), DRAFT_CONTENT.body(), revision, null, null, null, null);
    }

    private static DocumentVersionView version(UUID id, long versionNumber, DocumentContent content) {
        return new DocumentVersionView(id, DOCUMENT, versionNumber, content.title(), content.description(),
                content.type(), content.tags(), content.body(), null, null);
    }

    private static void assertRefused(String code, ThrowingCallable change) {
        assertThatThrownBy(change).isInstanceOfSatisfying(ApiException.class,
                exception -> assertThat(exception.code()).isEqualTo(code));
    }
}
