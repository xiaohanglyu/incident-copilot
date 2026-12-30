package dev.xiaohanglyu.incidentcopilot.knowledge.service;

import java.util.Optional;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.repository.ProjectRepository;
import dev.xiaohanglyu.incidentcopilot.access.security.AccessGuard;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.KnowledgeBaseInput.NewKnowledgeBase;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.KnowledgeBaseInput.SettingsChange;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.KnowledgeBaseView;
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

/** The rules for changing a project's knowledge bases. */
class KnowledgeBaseManagementTest {

    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID PROJECT = UUID.randomUUID();
    private static final UUID BASE = UUID.randomUUID();

    private final KnowledgeBaseRepository knowledgeBaseRepository = mock(KnowledgeBaseRepository.class);
    private final DocumentRepository documentRepository = mock(DocumentRepository.class);
    private final ProjectRepository projectRepository = mock(ProjectRepository.class);
    private final AccessGuard accessGuard = mock(AccessGuard.class);
    private final KnowledgeBaseManagement knowledgeBaseManagement = new KnowledgeBaseManagement(
            knowledgeBaseRepository, documentRepository, projectRepository, accessGuard);

    @BeforeEach
    void beginTransactionWithABaseAtRevisionTwo() {
        TransactionSynchronizationManager.initSynchronization();
        when(knowledgeBaseRepository.lockProject(PROJECT)).thenReturn(true);
        when(knowledgeBaseRepository.find(PROJECT, BASE)).thenReturn(Optional.of(new KnowledgeBaseView(BASE, PROJECT,
                "Operations", "Runbooks", true, 0, 2, null, null, null, null)));
        when(knowledgeBaseRepository.update(any(), any(), anyLong(), any(), any(), anyBoolean(), any()))
                .thenReturn(true);
    }

    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void returnsTheCreatedBase() {
        NewKnowledgeBase guides = new NewKnowledgeBase("Guides", null, true);
        KnowledgeBaseView inserted = new KnowledgeBaseView(UUID.randomUUID(), PROJECT, "Guides", null, true, 0, 1,
                null, null, null, null);
        when(knowledgeBaseRepository.insert(PROJECT, guides, ACTOR)).thenReturn(inserted);

        assertThat(knowledgeBaseManagement.create(ACTOR, PROJECT, guides)).isEqualTo(inserted);
    }

    @Test
    void changesOnlyTheSuppliedSettings() {
        knowledgeBaseManagement.update(ACTOR, PROJECT, BASE, new SettingsChange(2, null, false, null, false));

        verify(knowledgeBaseRepository).update(PROJECT, BASE, 2, "Operations", "Runbooks", false, ACTOR);
    }

    @Test
    void renamesABaseAndClearsItsDescription() {
        knowledgeBaseManagement.update(ACTOR, PROJECT, BASE, new SettingsChange(2, "Guides", true, null, null));

        verify(knowledgeBaseRepository).update(PROJECT, BASE, 2, "Guides", null, true, ACTOR);
    }

    @Test
    void refusesAStaleRevision() {
        assertRefused("KNOWLEDGE_BASE_REVISION_CONFLICT", () -> knowledgeBaseManagement.update(ACTOR, PROJECT, BASE,
                new SettingsChange(1, "Guides", false, null, null)));

        assertNothingUpdated();
    }

    @Test
    void refusesANameAnotherBaseUses() {
        when(knowledgeBaseRepository.isNameTakenByAnother(PROJECT, "Guides", BASE)).thenReturn(true);
        when(knowledgeBaseRepository.isNameTaken(PROJECT, "Guides")).thenReturn(true);

        assertRefused("KNOWLEDGE_BASE_NAME_ALREADY_EXISTS", () -> knowledgeBaseManagement.update(ACTOR, PROJECT, BASE,
                new SettingsChange(2, "Guides", false, null, null)));
        assertRefused("KNOWLEDGE_BASE_NAME_ALREADY_EXISTS",
                () -> knowledgeBaseManagement.create(ACTOR, PROJECT, new NewKnowledgeBase("Guides", null, true)));

        assertNothingUpdated();
        verify(knowledgeBaseRepository, never()).insert(any(), any(), any());
    }

    @Test
    void deletesTheDocumentsWithTheBase() {
        when(knowledgeBaseRepository.markDeleted(PROJECT, BASE, ACTOR)).thenReturn(true);

        knowledgeBaseManagement.delete(ACTOR, PROJECT, BASE);

        verify(documentRepository).markAllDeleted(PROJECT, BASE, ACTOR);
    }

    @Test
    void leavesDocumentsAloneWhenTheBaseIsNotFound() {
        assertRefused("KNOWLEDGE_BASE_NOT_FOUND", () -> knowledgeBaseManagement.delete(ACTOR, PROJECT, BASE));

        verify(documentRepository, never()).markAllDeleted(any(), any(), any());
    }

    @Test
    void countsDraftsOnlyForDocumentManagers() {
        KnowledgeBaseView asManager = new KnowledgeBaseView(BASE, PROJECT, "Operations", null, true, 2, 2, null, null,
                null, null);
        KnowledgeBaseView asReader = new KnowledgeBaseView(BASE, PROJECT, "Operations", null, true, 1, 2, null, null,
                null, null);
        when(knowledgeBaseRepository.find(PROJECT, BASE)).thenReturn(Optional.of(asManager));
        when(knowledgeBaseRepository.findForReader(PROJECT, BASE)).thenReturn(Optional.of(asReader));

        assertThat(knowledgeBaseManagement.get(ACTOR, PROJECT, BASE)).isEqualTo(asReader);
        when(accessGuard.isAllowed(ACTOR, Permission.MANAGE_DOCUMENTS, PROJECT)).thenReturn(true);
        assertThat(knowledgeBaseManagement.get(ACTOR, PROJECT, BASE)).isEqualTo(asManager);
    }

    @Test
    void refusesAnActorWhoLostThePermissionWhileWaiting() {
        doThrow(new AccessDeniedException("Not allowed")).when(accessGuard)
                .require(ACTOR, Permission.MANAGE_DOCUMENTS, PROJECT);

        assertThatThrownBy(() -> knowledgeBaseManagement.delete(ACTOR, PROJECT, BASE))
                .isInstanceOf(AccessDeniedException.class);

        verify(knowledgeBaseRepository, never()).markDeleted(any(), any(), any());
    }

    @Test
    void reportsAnUnknownProject() {
        UUID unknownProject = UUID.randomUUID();

        assertRefused("PROJECT_NOT_FOUND",
                () -> knowledgeBaseManagement.create(ACTOR, unknownProject, new NewKnowledgeBase("Guides", null, true)));
        assertRefused("PROJECT_NOT_FOUND", () -> knowledgeBaseManagement.list(ACTOR, unknownProject, new PageQuery(0, 10)));
    }

    private void assertNothingUpdated() {
        verify(knowledgeBaseRepository, never()).update(any(), any(), anyLong(), any(), any(), anyBoolean(), any());
    }

    private static void assertRefused(String code, ThrowingCallable change) {
        assertThatThrownBy(change).isInstanceOfSatisfying(ApiException.class,
                exception -> assertThat(exception.code()).isEqualTo(code));
    }
}
