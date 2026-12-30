package dev.xiaohanglyu.incidentcopilot.access.service;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.Role;
import dev.xiaohanglyu.incidentcopilot.access.repository.AccessLock;
import dev.xiaohanglyu.incidentcopilot.access.repository.AccountRepository;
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
 * The rules that keep an active admin, and an active owner in every active project.
 */
class UserAdministrationTest {

    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID USER = UUID.randomUUID();

    private final AccountRepository accountRepository = mock(AccountRepository.class);
    private final UserAdministration userAdministration = new UserAdministration(accountRepository,
            mock(AccessLock.class), mock(AccessGuard.class));

    @BeforeEach
    void beginTransactionWithAnActiveUser() {
        TransactionSynchronizationManager.initSynchronization();
        when(accountRepository.findStatus(USER)).thenReturn(Optional.of(AccountStatus.ACTIVE));
    }

    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void refusesToTakeTheAdminRoleFromTheLastActiveAdmin() {
        when(accountRepository.isActiveAdmin(USER)).thenReturn(true);

        assertRefused(() -> userAdministration.replaceGlobalRoles(ACTOR, USER, List.of()), "LAST_ACTIVE_ADMIN");

        verify(accountRepository, never()).replaceGlobalRoles(any(), any());
    }

    @Test
    void takesTheAdminRoleWhileAnotherActiveAdminRemains() {
        when(accountRepository.isActiveAdmin(USER)).thenReturn(true);
        when(accountRepository.hasOtherActiveAdmin(USER)).thenReturn(true);

        userAdministration.replaceGlobalRoles(ACTOR, USER, List.of());

        verify(accountRepository).replaceGlobalRoles(USER, Set.of());
    }

    @Test
    void letsTheLastActiveAdminKeepTheAdminRole() {
        when(accountRepository.isActiveAdmin(USER)).thenReturn(true);

        userAdministration.replaceGlobalRoles(ACTOR, USER, List.of("ADMIN"));

        verify(accountRepository).replaceGlobalRoles(USER, Set.of(Role.ADMIN));
    }

    @Test
    void refusesToDisableTheLastActiveAdmin() {
        when(accountRepository.isActiveAdmin(USER)).thenReturn(true);

        assertRefused(() -> userAdministration.changeStatus(ACTOR, USER, "DISABLED"), "LAST_ACTIVE_ADMIN");

        verify(accountRepository, never()).disable(any(), any());
    }

    @Test
    void disablesAnAdminWhileAnotherActiveAdminRemains() {
        when(accountRepository.isActiveAdmin(USER)).thenReturn(true);
        when(accountRepository.hasOtherActiveAdmin(USER)).thenReturn(true);

        userAdministration.changeStatus(ACTOR, USER, "DISABLED");

        verify(accountRepository).disable(USER, ACTOR);
    }

    @Test
    void refusesToDisableTheLastActiveOwnerOfAProject() {
        when(accountRepository.isLastActiveOwnerOfAnyProject(USER)).thenReturn(true);

        assertRefused(() -> userAdministration.changeStatus(ACTOR, USER, "DISABLED"), "LAST_ACTIVE_PROJECT_OWNER");

        verify(accountRepository, never()).disable(any(), any());
    }

    private static void assertRefused(ThrowingCallable change, String code) {
        assertThatThrownBy(change).isInstanceOfSatisfying(ApiException.class,
                exception -> assertThat(exception.code()).isEqualTo(code));
    }
}
