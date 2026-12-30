package dev.xiaohanglyu.incidentcopilot.access.security;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.Grants;
import dev.xiaohanglyu.incidentcopilot.access.domain.Role;
import dev.xiaohanglyu.incidentcopilot.access.repository.GrantRepository;
import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.core.Authentication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The active-project check Project Chat uses on top of the permission matrix.
 */
class AccessGuardTest {

    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID PROJECT = UUID.randomUUID();

    private final GrantRepository grantRepository = mock(GrantRepository.class);
    private final AccessGuard accessGuard = new AccessGuard(grantRepository);
    private final Authentication authentication = signedIn();

    @Test
    void allowsEveryProjectRoleInAnActiveProject() {
        projectIs(AccountStatus.ACTIVE);

        for (Role role : Set.of(Role.PROJECT_OWNER, Role.ON_CALL_ENGINEER, Role.STAKEHOLDER)) {
            grantsAre(Set.of(), Map.of(PROJECT, Set.of(role)));
            assertThat(accessGuard.hasActiveProjectPermission(authentication, PROJECT, "VIEW_PROJECT")).as(role.name())
                    .isTrue();
        }
    }

    @Test
    void allowsAnAdminInAnyActiveProject() {
        projectIs(AccountStatus.ACTIVE);
        grantsAre(Set.of(Role.ADMIN), Map.of());

        assertThat(accessGuard.hasActiveProjectPermission(authentication, PROJECT, "VIEW_PROJECT")).isTrue();
    }

    @Test
    void refusesEveryoneInADisabledProjectEvenWhereViewingItIsAllowed() {
        projectIs(AccountStatus.DISABLED);
        grantsAre(Set.of(Role.ADMIN), Map.of(PROJECT, Set.of(Role.PROJECT_OWNER)));

        assertThat(accessGuard.hasProjectPermission(authentication, PROJECT, "VIEW_PROJECT")).isTrue();
        assertThat(accessGuard.hasActiveProjectPermission(authentication, PROJECT, "VIEW_PROJECT")).isFalse();
    }

    @Test
    void refusesANonMember() {
        projectIs(AccountStatus.ACTIVE);
        grantsAre(Set.of(), Map.of(UUID.randomUUID(), Set.of(Role.PROJECT_OWNER)));

        assertThat(accessGuard.hasActiveProjectPermission(authentication, PROJECT, "VIEW_PROJECT")).isFalse();
    }

    @Test
    void letsOnlyAnAdminThroughToAnUnknownProjectsNotFound() {
        when(grantRepository.findProjectStatus(PROJECT)).thenReturn(Optional.empty());

        grantsAre(Set.of(Role.ADMIN), Map.of());
        assertThat(accessGuard.hasActiveProjectPermission(authentication, PROJECT, "VIEW_PROJECT")).isTrue();

        grantsAre(Set.of(), Map.of());
        assertThat(accessGuard.hasActiveProjectPermission(authentication, PROJECT, "VIEW_PROJECT")).isFalse();
    }

    @Test
    void reportsAnUnavailableDatabaseInsteadOfDeciding() {
        when(grantRepository.findProjectStatus(PROJECT)).thenThrow(new DataAccessResourceFailureException("down"));

        assertThatThrownBy(() -> accessGuard.hasActiveProjectPermission(authentication, PROJECT, "VIEW_PROJECT"))
                .isInstanceOfSatisfying(ApiException.class,
                        exception -> assertThat(exception.code()).isEqualTo("AUTHORIZATION_UNAVAILABLE"));
    }

    private void projectIs(AccountStatus status) {
        when(grantRepository.findProjectStatus(PROJECT)).thenReturn(Optional.of(status));
    }

    private void grantsAre(Set<Role> globalRoles, Map<UUID, Set<Role>> projectRoles) {
        when(grantRepository.findGrants(ACTOR)).thenReturn(new Grants(ACTOR, globalRoles, projectRoles));
    }

    private static Authentication signedIn() {
        AuthenticatedUser user = mock(AuthenticatedUser.class);
        when(user.userId()).thenReturn(ACTOR);
        Authentication authentication = mock(Authentication.class);
        when(authentication.getPrincipal()).thenReturn(user);
        return authentication;
    }
}
