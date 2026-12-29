package dev.xiaohanglyu.incidentcopilot.investigation.service;

import java.util.Optional;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRecord;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRepository;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentAccess;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentAccess.ProjectAccess;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.access.AccessDeniedException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InvestigationAccessTest {

    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID PROJECT = UUID.randomUUID();
    private static final IncidentRecord INCIDENT = incidentWith(IncidentStatus.INVESTIGATING);

    private final IncidentAccess incidentAccess = mock(IncidentAccess.class);
    private final IncidentRepository incidentRepository = mock(IncidentRepository.class);
    private final InvestigationAccess investigationAccess = new InvestigationAccess(incidentAccess,
            incidentRepository);
    private final ProjectAccess projectAccess = new ProjectAccess(null, PROJECT, AccountStatus.ACTIVE);

    @BeforeEach
    void letTheActorReadTheProject() {
        when(incidentAccess.requireProjectWideReadable(ACTOR, PROJECT)).thenReturn(projectAccess);
        when(incidentRepository.find(PROJECT, INCIDENT.id())).thenReturn(Optional.of(INCIDENT));
        when(incidentRepository.lockForUpdate(PROJECT, INCIDENT.id())).thenReturn(Optional.of(INCIDENT));
    }

    @Test
    void returnsTheIncidentToAnActorWhoMayReadItsInvestigation() {
        when(incidentAccess.canViewInvestigationHistory(projectAccess, INCIDENT)).thenReturn(true);

        assertThat(investigationAccess.requireReadable(ACTOR, PROJECT, INCIDENT.id())).isSameAs(INCIDENT);
    }

    @Test
    void refusesAnActorWhoMayNotReadTheInvestigation() {
        assertDenied(() -> investigationAccess.requireReadable(ACTOR, PROJECT, INCIDENT.id()));
    }

    @Test
    void locksTheIncidentForAnActorWhoMayCreateASession() {
        when(incidentAccess.canSendFirstMessage(projectAccess, INCIDENT)).thenReturn(true);

        assertThat(investigationAccess.lockForNewSession(ACTOR, PROJECT, INCIDENT.id())).isSameAs(INCIDENT);
    }

    @Test
    void refusesANewSessionToAnActorWhoMayOnlyContinueOne() {
        when(incidentAccess.canContinueInvestigation(projectAccess, INCIDENT)).thenReturn(true);

        assertDenied(() -> investigationAccess.lockForNewSession(ACTOR, PROJECT, INCIDENT.id()));
    }

    @Test
    void locksTheIncidentForAnActorWhoMayContinueTheInvestigation() {
        when(incidentAccess.canContinueInvestigation(projectAccess, INCIDENT)).thenReturn(true);

        assertThat(investigationAccess.lockForExistingSession(ACTOR, PROJECT, INCIDENT.id())).isSameAs(INCIDENT);
    }

    @Test
    void refusesAnExistingSessionToAnActorWhoMayNotContinueTheInvestigation() {
        assertDenied(() -> investigationAccess.lockForExistingSession(ACTOR, PROJECT, INCIDENT.id()));
    }

    @Test
    void reportsAMissingIncident() {
        UUID missing = UUID.randomUUID();

        assertCode(() -> investigationAccess.requireReadable(ACTOR, PROJECT, missing), "INCIDENT_NOT_FOUND");
        assertCode(() -> investigationAccess.lockForNewSession(ACTOR, PROJECT, missing), "INCIDENT_NOT_FOUND");
        assertCode(() -> investigationAccess.lockForExistingSession(ACTOR, PROJECT, missing), "INCIDENT_NOT_FOUND");
    }

    @Test
    void checksProjectAccessBeforeLookingUpTheIncident() {
        IncidentRepository untouched = mock(IncidentRepository.class);
        InvestigationAccess refusing = new InvestigationAccess(incidentAccess, untouched);
        when(incidentAccess.requireProjectWideReadable(ACTOR, PROJECT)).thenThrow(new AccessDeniedException("No"));

        assertDenied(() -> refusing.requireReadable(ACTOR, PROJECT, INCIDENT.id()));
        assertDenied(() -> refusing.lockForNewSession(ACTOR, PROJECT, INCIDENT.id()));
        assertDenied(() -> refusing.lockForExistingSession(ACTOR, PROJECT, INCIDENT.id()));
        verifyNoInteractions(untouched);
    }

    @Test
    void acceptsAnIncidentUnderInvestigation() {
        assertThatCode(() -> investigationAccess.requireInvestigating(INCIDENT)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "INVESTIGATING")
    void refusesAnIncidentInAnyOtherStatus(IncidentStatus status) {
        assertCode(() -> investigationAccess.requireInvestigating(incidentWith(status)), "INVESTIGATION_NOT_ACTIVE");
    }

    private static IncidentRecord incidentWith(IncidentStatus status) {
        UserReference investigator = new UserReference(ACTOR, "Investigator");
        return new IncidentRecord(UUID.randomUUID(), "INC-1", PROJECT, null, status, investigator, investigator, null,
                null, 1);
    }

    private static void assertDenied(ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOf(AccessDeniedException.class);
    }

    private static void assertCode(ThrowingCallable action, String code) {
        assertThatThrownBy(action).isInstanceOfSatisfying(ApiException.class,
                exception -> assertThat(exception.code()).isEqualTo(code));
    }
}
