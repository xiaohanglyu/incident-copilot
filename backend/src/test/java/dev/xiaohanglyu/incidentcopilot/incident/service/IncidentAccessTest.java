package dev.xiaohanglyu.incidentcopilot.incident.service;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.Grants;
import dev.xiaohanglyu.incidentcopilot.access.domain.Role;
import dev.xiaohanglyu.incidentcopilot.access.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.access.repository.GrantRepository;
import dev.xiaohanglyu.incidentcopilot.access.security.AccessGuard;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRecord;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentAccess.ProjectAccess;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentAccess.Visibility;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The project-wide read decision that single incidents and their investigations share.
 */
class IncidentAccessTest {

    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID PROJECT = UUID.randomUUID();

    private final AccessGuard accessGuard = mock(AccessGuard.class);
    private final GrantRepository grantRepository = mock(GrantRepository.class);
    private final IncidentAccess incidentAccess = new IncidentAccess(accessGuard, grantRepository);

    @Test
    void letsEveryProjectWideReaderReadInAnActiveProject() {
        projectIs(AccountStatus.ACTIVE);

        for (Role role : Set.of(Role.PROJECT_OWNER, Role.ON_CALL_ENGINEER)) {
            grantsAre(Set.of(), Map.of(PROJECT, Set.of(role)));
            ProjectAccess access = incidentAccess.requireProjectWideReadable(ACTOR, PROJECT);
            assertThat(access.projectId()).as(role.name()).isEqualTo(PROJECT);
            assertThat(access.projectStatus()).as(role.name()).isEqualTo(AccountStatus.ACTIVE);
        }
    }

    @Test
    void letsAnAdminReadWithoutMembership() {
        projectIs(AccountStatus.ACTIVE);
        grantsAre(Set.of(Role.ADMIN), Map.of());

        assertThat(incidentAccess.requireProjectWideReadable(ACTOR, PROJECT).projectId()).isEqualTo(PROJECT);
    }

    @Test
    void refusesAStakeholderWhoMayOnlyReadSharedIncidents() {
        projectIs(AccountStatus.ACTIVE);
        grantsAre(Set.of(), Map.of(PROJECT, Set.of(Role.STAKEHOLDER)));

        assertThat(incidentAccess.requireReadable(incidentAccess.load(ACTOR, PROJECT)))
                .isEqualTo(Visibility.SHARED_ONLY);
        assertThatThrownBy(() -> incidentAccess.requireProjectWideReadable(ACTOR, PROJECT))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void distinguishesProjectWideSharedOnlyAndDeniedReads() {
        projectIs(AccountStatus.ACTIVE);

        grantsAre(Set.of(), Map.of(PROJECT, Set.of(Role.ON_CALL_ENGINEER)));
        assertThat(incidentAccess.requireReadable(incidentAccess.load(ACTOR, PROJECT))).isEqualTo(Visibility.PROJECT);

        grantsAre(Set.of(), Map.of(PROJECT, Set.of(Role.STAKEHOLDER)));
        assertThat(incidentAccess.requireReadable(incidentAccess.load(ACTOR, PROJECT)))
                .isEqualTo(Visibility.SHARED_ONLY);

        grantsAre(Set.of(), Map.of());
        ProjectAccess withoutRole = incidentAccess.load(ACTOR, PROJECT);
        assertThatThrownBy(() -> incidentAccess.requireReadable(withoutRole))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void refusesAnActorWithoutARoleInTheProject() {
        projectIs(AccountStatus.ACTIVE);
        grantsAre(Set.of(), Map.of(UUID.randomUUID(), Set.of(Role.PROJECT_OWNER)));

        assertThatThrownBy(() -> incidentAccess.requireProjectWideReadable(ACTOR, PROJECT))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void keepsADisabledProjectReadableToAdminsOnly() {
        projectIs(AccountStatus.DISABLED);

        grantsAre(Set.of(Role.ADMIN), Map.of());
        assertThat(incidentAccess.requireProjectWideReadable(ACTOR, PROJECT).projectStatus())
                .isEqualTo(AccountStatus.DISABLED);

        for (Role role : Set.of(Role.PROJECT_OWNER, Role.ON_CALL_ENGINEER, Role.STAKEHOLDER)) {
            grantsAre(Set.of(), Map.of(PROJECT, Set.of(role)));
            assertThatThrownBy(() -> incidentAccess.requireProjectWideReadable(ACTOR, PROJECT)).as(role.name())
                    .isInstanceOf(AccessDeniedException.class);
        }
    }

    @Test
    void reportsAnUnknownProjectOnlyToAnActorWhoCouldReadEveryProject() {
        when(grantRepository.findProjectStatus(PROJECT)).thenReturn(Optional.empty());

        grantsAre(Set.of(Role.ADMIN), Map.of());
        assertThatThrownBy(() -> incidentAccess.requireProjectWideReadable(ACTOR, PROJECT))
                .isInstanceOfSatisfying(ApiException.class,
                        failure -> assertThat(failure.code()).isEqualTo("PROJECT_NOT_FOUND"));

        grantsAre(Set.of(), Map.of(PROJECT, Set.of(Role.PROJECT_OWNER)));
        assertThatThrownBy(() -> incidentAccess.requireProjectWideReadable(ACTOR, PROJECT))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void decidesFromTheGrantsReadForEachRequest() {
        projectIs(AccountStatus.ACTIVE);
        grantsAre(Set.of(), Map.of(PROJECT, Set.of(Role.ON_CALL_ENGINEER)));
        incidentAccess.requireProjectWideReadable(ACTOR, PROJECT);

        grantsAre(Set.of(), Map.of(PROJECT, Set.of(Role.STAKEHOLDER)));

        assertThatThrownBy(() -> incidentAccess.requireProjectWideReadable(ACTOR, PROJECT))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void doesNotLetAProjectWideReaderSendInAnotherInvestigatorsSession() {
        projectIs(AccountStatus.ACTIVE);
        grantsAre(Set.of(), Map.of(PROJECT, Set.of(Role.PROJECT_OWNER)));
        IncidentRecord incident = incidentInvestigatedBy(UUID.randomUUID());

        ProjectAccess access = incidentAccess.requireProjectWideReadable(ACTOR, PROJECT);

        assertThat(incidentAccess.canContinueInvestigation(access, incident)).isFalse();
        assertThat(incidentAccess.canSendFirstMessage(access, incident)).isFalse();
    }

    private void projectIs(AccountStatus status) {
        when(grantRepository.findProjectStatus(PROJECT)).thenReturn(Optional.of(status));
    }

    private void grantsAre(Set<Role> globalRoles, Map<UUID, Set<Role>> projectRoles) {
        when(accessGuard.grantsOf(ACTOR)).thenReturn(new Grants(ACTOR, globalRoles, projectRoles));
    }

    private static IncidentRecord incidentInvestigatedBy(UUID investigatorId) {
        UserReference investigator = new UserReference(investigatorId, "Investigator");
        return new IncidentRecord(UUID.randomUUID(), "INC-1", PROJECT, null, IncidentStatus.INVESTIGATING,
                investigator, investigator, null, null, 1);
    }
}
