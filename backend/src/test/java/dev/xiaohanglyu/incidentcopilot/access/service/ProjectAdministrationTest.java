package dev.xiaohanglyu.incidentcopilot.access.service;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.Role;
import dev.xiaohanglyu.incidentcopilot.access.dto.ProjectView;
import dev.xiaohanglyu.incidentcopilot.access.repository.AccessLock;
import dev.xiaohanglyu.incidentcopilot.access.repository.AccountRepository;
import dev.xiaohanglyu.incidentcopilot.access.repository.ProjectRepository;
import dev.xiaohanglyu.incidentcopilot.access.security.AccessGuard;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The rule that an active project always keeps an active owner.
 */
class ProjectAdministrationTest {

    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID PROJECT = UUID.randomUUID();
    private static final UUID OWNER = UUID.randomUUID();

    private final ProjectRepository projectRepository = mock(ProjectRepository.class);
    private final AccountRepository accountRepository = mock(AccountRepository.class);
    private final ProjectAdministration projectAdministration = new ProjectAdministration(projectRepository,
            accountRepository, mock(AccessLock.class), mock(AccessGuard.class));

    @BeforeEach
    void beginTransactionWithAnActiveOwner() {
        TransactionSynchronizationManager.initSynchronization();
        projectIs(AccountStatus.ACTIVE);
        when(accountRepository.findStatus(OWNER)).thenReturn(Optional.of(AccountStatus.ACTIVE));
        when(projectRepository.findMemberRoles(PROJECT, OWNER)).thenReturn(Set.of(Role.PROJECT_OWNER));
    }

    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void refusesToRemoveTheLastActiveOwner() {
        assertLastOwnerKept(() -> projectAdministration.removeMember(ACTOR, PROJECT, OWNER));

        verify(projectRepository, never()).removeMember(any(), any());
    }

    @Test
    void removesAnOwnerWhileAnotherActiveOwnerRemains() {
        when(projectRepository.hasActiveOwnerOtherThan(PROJECT, OWNER)).thenReturn(true);

        projectAdministration.removeMember(ACTOR, PROJECT, OWNER);

        verify(projectRepository).removeMember(PROJECT, OWNER);
    }

    @Test
    void refusesToTakeTheOwnerRoleFromTheLastActiveOwner() {
        assertLastOwnerKept(
                () -> projectAdministration.replaceMemberRoles(ACTOR, PROJECT, OWNER, List.of("STAKEHOLDER")));

        verify(projectRepository, never()).replaceMemberRoles(any(), any(), any());
    }

    @Test
    void takesTheOwnerRoleWhileAnotherActiveOwnerRemains() {
        when(projectRepository.hasActiveOwnerOtherThan(PROJECT, OWNER)).thenReturn(true);

        projectAdministration.replaceMemberRoles(ACTOR, PROJECT, OWNER, List.of("STAKEHOLDER"));

        verify(projectRepository).replaceMemberRoles(PROJECT, OWNER, Set.of(Role.STAKEHOLDER));
    }

    @Test
    void addsARoleToTheLastActiveOwnerWhoStaysOwner() {
        projectAdministration.replaceMemberRoles(ACTOR, PROJECT, OWNER,
                List.of("PROJECT_OWNER", "ON_CALL_ENGINEER"));

        verify(projectRepository).replaceMemberRoles(PROJECT, OWNER,
                Set.of(Role.PROJECT_OWNER, Role.ON_CALL_ENGINEER));
    }

    @Test
    void removesTheLastOwnerOfADisabledProject() {
        projectIs(AccountStatus.DISABLED);

        projectAdministration.removeMember(ACTOR, PROJECT, OWNER);

        verify(projectRepository).removeMember(PROJECT, OWNER);
    }

    private void projectIs(AccountStatus status) {
        when(projectRepository.find(PROJECT)).thenReturn(
                Optional.of(new ProjectView(PROJECT, "Commerce", null, status, ACTOR, null, null)));
    }

    private static void assertLastOwnerKept(ThrowingCallable change) {
        assertThatThrownBy(change).isInstanceOfSatisfying(ApiException.class,
                exception -> assertThat(exception.code()).isEqualTo("LAST_ACTIVE_PROJECT_OWNER"));
    }
}
