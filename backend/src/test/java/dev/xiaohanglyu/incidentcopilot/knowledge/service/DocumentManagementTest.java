package dev.xiaohanglyu.incidentcopilot.knowledge.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.repository.ProjectRepository;
import dev.xiaohanglyu.incidentcopilot.access.security.AccessGuard;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentContent;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentSource;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentStatus;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentType;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentDraftView;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentInput.DraftChange;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentInput.NewDocument;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentInput.SettingsChange;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentView;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.KnowledgeBaseView;
import dev.xiaohanglyu.incidentcopilot.knowledge.repository.DocumentDraftRepository;
import dev.xiaohanglyu.incidentcopilot.knowledge.repository.DocumentRepository;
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
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The rules for creating, saving, moving, and deleting documents. */
class DocumentManagementTest {

    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID PROJECT = UUID.randomUUID();
    private static final UUID BASE = UUID.randomUUID();
    private static final UUID OTHER_BASE = UUID.randomUUID();
    private static final UUID DOCUMENT = UUID.randomUUID();
    private static final DocumentContent CONTENT = new DocumentContent("Failover", null, DocumentType.RUNBOOK,
            List.of(), "# Steps");

    private final DocumentRepository documentRepository = mock(DocumentRepository.class);
    private final DocumentDraftRepository draftRepository = mock(DocumentDraftRepository.class);
    private final KnowledgeBaseRepository knowledgeBaseRepository = mock(KnowledgeBaseRepository.class);
    private final AccessGuard accessGuard = mock(AccessGuard.class);
    private final DocumentManagement documentManagement = new DocumentManagement(documentRepository, draftRepository,
            knowledgeBaseRepository, mock(ProjectRepository.class), accessGuard);

    @BeforeEach
    void beginTransactionWithADocumentAtRevisionTwoAndADraftAtRevisionFive() {
        TransactionSynchronizationManager.initSynchronization();
        when(knowledgeBaseRepository.lockProject(PROJECT)).thenReturn(true);
        when(knowledgeBaseRepository.find(PROJECT, BASE)).thenReturn(Optional.of(base(BASE)));
        when(knowledgeBaseRepository.find(PROJECT, OTHER_BASE)).thenReturn(Optional.of(base(OTHER_BASE)));
        when(documentRepository.find(PROJECT, DOCUMENT)).thenReturn(Optional.of(document(true)));
        when(draftRepository.find(PROJECT, DOCUMENT)).thenReturn(Optional.of(draft("Failover", 5)));
        when(documentRepository.update(any(), any(), anyLong(), any(), anyBoolean(), any())).thenReturn(true);
        when(draftRepository.update(any(), any(), anyLong(), any(), any())).thenReturn(true);
    }

    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void createsADocumentWithItsDraft() {
        when(documentRepository.insert(PROJECT, BASE, DocumentSource.MANUAL, ACTOR)).thenReturn(DOCUMENT);

        DocumentView created = documentManagement.create(ACTOR, PROJECT, new NewDocument(BASE, CONTENT));

        assertThat(created.id()).isEqualTo(DOCUMENT);
        verify(draftRepository).insert(PROJECT, DOCUMENT, CONTENT, ACTOR);
    }

    @Test
    void savesTheDraftWithoutChangingTheDocumentsSettings() {
        documentManagement.saveDraft(ACTOR, PROJECT, DOCUMENT, new DraftChange(5, CONTENT));

        verify(draftRepository).update(PROJECT, DOCUMENT, 5, CONTENT, ACTOR);
        assertSettingsKept();
    }

    @Test
    void refusesAStaleDraftSave() {
        assertRefused("DOCUMENT_DRAFT_REVISION_CONFLICT",
                () -> documentManagement.saveDraft(ACTOR, PROJECT, DOCUMENT, new DraftChange(4, CONTENT)));

        verify(draftRepository, never()).update(any(), any(), anyLong(), any(), any());
    }

    @Test
    void refusesATitleAnotherDocumentInTheBaseUses() {
        when(documentRepository.isTitleTakenByAnother(BASE, "Failover", DOCUMENT)).thenReturn(true);
        when(documentRepository.isTitleTaken(BASE, "Failover")).thenReturn(true);

        assertRefused("DOCUMENT_TITLE_ALREADY_EXISTS",
                () -> documentManagement.saveDraft(ACTOR, PROJECT, DOCUMENT, new DraftChange(5, CONTENT)));
        assertRefused("DOCUMENT_TITLE_ALREADY_EXISTS",
                () -> documentManagement.create(ACTOR, PROJECT, new NewDocument(BASE, CONTENT)));

        verify(draftRepository, never()).update(any(), any(), anyLong(), any(), any());
        verify(documentRepository, never()).insert(any(), any(), any(), any());
    }

    @Test
    void startsADraftOfAPublishedDocumentFromItsCurrentVersion() {
        when(documentRepository.find(PROJECT, DOCUMENT)).thenReturn(Optional.of(document(false)));
        when(draftRepository.find(PROJECT, DOCUMENT)).thenReturn(Optional.empty(),
                Optional.of(draft("Failover", 9)));
        when(draftRepository.findStartingPoint(PROJECT, DOCUMENT)).thenReturn(Optional.of(draft("Failover", 8)));

        documentManagement.saveDraft(ACTOR, PROJECT, DOCUMENT, new DraftChange(8, CONTENT));

        verify(draftRepository).insertAfter(PROJECT, DOCUMENT, 8, CONTENT, ACTOR);
        verify(draftRepository, never()).update(any(), any(), anyLong(), any(), any());
    }

    @Test
    void refusesASaveFromBeforeTheCurrentVersion() {
        when(draftRepository.find(PROJECT, DOCUMENT)).thenReturn(Optional.empty());
        when(draftRepository.findStartingPoint(PROJECT, DOCUMENT)).thenReturn(Optional.of(draft("Failover", 8)));

        assertRefused("DOCUMENT_DRAFT_REVISION_CONFLICT",
                () -> documentManagement.saveDraft(ACTOR, PROJECT, DOCUMENT, new DraftChange(7, CONTENT)));

        verify(draftRepository, never()).insertAfter(any(), any(), anyLong(), any(), any());
    }

    @Test
    void showsAReaderOnlyPublishedDocuments() {
        assertRefused("DOCUMENT_NOT_FOUND", () -> documentManagement.get(ACTOR, PROJECT, DOCUMENT));

        when(accessGuard.isAllowed(ACTOR, Permission.MANAGE_DOCUMENTS, PROJECT)).thenReturn(true);
        assertThat(documentManagement.get(ACTOR, PROJECT, DOCUMENT)).isEqualTo(document(true));
    }

    @Test
    void refusesAMoveToABaseThatUsesThePendingTitle() {
        when(draftRepository.find(PROJECT, DOCUMENT)).thenReturn(Optional.of(draft("Switchover", 5)));
        when(documentRepository.isTitleTakenByAnother(OTHER_BASE, "Switchover", DOCUMENT)).thenReturn(true);

        assertRefused("DOCUMENT_TITLE_ALREADY_EXISTS", () -> documentManagement.update(ACTOR, PROJECT, DOCUMENT,
                new SettingsChange(2, OTHER_BASE, null)));

        assertSettingsKept();
    }

    @Test
    void movesADocumentAndKeepsItsAiRetrievalSetting() {
        documentManagement.update(ACTOR, PROJECT, DOCUMENT, new SettingsChange(2, OTHER_BASE, null));

        verify(documentRepository).update(PROJECT, DOCUMENT, 2, OTHER_BASE, true, ACTOR);
    }

    @Test
    void turnsAiRetrievalOffAndKeepsTheBase() {
        documentManagement.update(ACTOR, PROJECT, DOCUMENT, new SettingsChange(2, null, false));

        verify(documentRepository).update(PROJECT, DOCUMENT, 2, BASE, false, ACTOR);
    }

    @Test
    void refusesAMoveToABaseThatUsesTheTitleOrIsNotInTheProject() {
        when(documentRepository.isTitleTakenByAnother(OTHER_BASE, "Failover", DOCUMENT)).thenReturn(true);

        assertRefused("DOCUMENT_TITLE_ALREADY_EXISTS", () -> documentManagement.update(ACTOR, PROJECT, DOCUMENT,
                new SettingsChange(2, OTHER_BASE, null)));
        assertRefused("KNOWLEDGE_BASE_NOT_FOUND", () -> documentManagement.update(ACTOR, PROJECT, DOCUMENT,
                new SettingsChange(2, UUID.randomUUID(), null)));

        assertSettingsKept();
    }

    @Test
    void refusesAStaleSettingsChange() {
        assertRefused("DOCUMENT_REVISION_CONFLICT",
                () -> documentManagement.update(ACTOR, PROJECT, DOCUMENT, new SettingsChange(1, null, false)));

        assertSettingsKept();
    }

    @Test
    void reportsAnUnknownDocumentBaseOrProject() {
        UUID unknown = UUID.randomUUID();

        assertRefused("DOCUMENT_NOT_FOUND", () -> documentManagement.delete(ACTOR, PROJECT, unknown));
        assertRefused("DOCUMENT_NOT_FOUND", () -> documentManagement.getDraft(PROJECT, unknown));
        assertRefused("KNOWLEDGE_BASE_NOT_FOUND",
                () -> documentManagement.create(ACTOR, PROJECT, new NewDocument(unknown, CONTENT)));
        assertRefused("PROJECT_NOT_FOUND",
                () -> documentManagement.create(ACTOR, unknown, new NewDocument(BASE, CONTENT)));
        assertRefused("PROJECT_NOT_FOUND", () -> documentManagement.list(ACTOR, unknown, null, new PageQuery(0, 10)));
    }

    @Test
    void refusesAnActorWhoLostThePermissionWhileWaiting() {
        doThrow(new AccessDeniedException("Not allowed")).when(accessGuard)
                .require(ACTOR, Permission.MANAGE_DOCUMENTS, PROJECT);

        assertThatThrownBy(() -> documentManagement.saveDraft(ACTOR, PROJECT, DOCUMENT, new DraftChange(5, CONTENT)))
                .isInstanceOf(AccessDeniedException.class);

        verify(draftRepository, never()).update(any(), any(), anyLong(), any(), any());
    }

    private void assertSettingsKept() {
        verify(documentRepository, never()).update(any(), any(), anyLong(), any(), anyBoolean(), any());
    }

    private static DocumentView document(boolean hasDraft) {
        return new DocumentView(DOCUMENT, PROJECT, BASE, DocumentSource.MANUAL, DocumentStatus.DRAFT, true, 2, null,
                null, hasDraft, "Failover", null, DocumentType.RUNBOOK, List.of(), "# Steps", null, null, null, null);
    }

    private static DocumentDraftView draft(String title, long revision) {
        return new DocumentDraftView(DOCUMENT, title, null, DocumentType.RUNBOOK, List.of(), "# Steps", revision,
                null, null, null, null);
    }

    private static KnowledgeBaseView base(UUID id) {
        return new KnowledgeBaseView(id, PROJECT, "Operations", null, true, 0, 1, null, null, null, null);
    }

    private static void assertRefused(String code, ThrowingCallable change) {
        assertThatThrownBy(change).isInstanceOfSatisfying(ApiException.class,
                exception -> assertThat(exception.code()).isEqualTo(code));
    }
}
