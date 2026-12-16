package dev.xiaohanglyu.incidentcopilot.incident.domain;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus.CANCELLED;
import static dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus.CLOSED;
import static dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus.INVESTIGATING;
import static dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus.OPEN;
import static dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus.RESOLVED;
import static org.assertj.core.api.Assertions.assertThat;

class IncidentTransitionTest {

    @Test
    void acceptsOnlyTheListedTransitions() {
        List<String> accepted = new ArrayList<>();
        for (IncidentStatus from : IncidentStatus.values()) {
            for (IncidentStatus to : IncidentStatus.values()) {
                IncidentTransition.between(from, to).ifPresent(transition -> accepted.add(from + ">" + to));
            }
        }

        assertThat(accepted).containsExactlyInAnyOrder("OPEN>INVESTIGATING", "INVESTIGATING>RESOLVED",
                "RESOLVED>INVESTIGATING", "RESOLVED>CLOSED", "OPEN>CANCELLED", "INVESTIGATING>CANCELLED");
    }

    @Test
    void rejectsAChangeToTheCurrentStatus() {
        for (IncidentStatus status : IncidentStatus.values()) {
            assertThat(IncidentTransition.between(status, status)).as(status.name()).isEmpty();
        }
    }

    @Test
    void namesEachTransitionAfterItsHeaderAction() {
        assertThat(IncidentTransition.between(OPEN, INVESTIGATING)).hasValue(IncidentTransition.START_INVESTIGATION);
        assertThat(IncidentTransition.between(INVESTIGATING, RESOLVED)).hasValue(IncidentTransition.CONFIRM_RESOLUTION);
        assertThat(IncidentTransition.between(RESOLVED, INVESTIGATING)).hasValue(IncidentTransition.REOPEN);
        assertThat(IncidentTransition.between(RESOLVED, CLOSED)).hasValue(IncidentTransition.CLOSE);
        assertThat(IncidentTransition.between(OPEN, CANCELLED)).hasValue(IncidentTransition.CANCEL);
        assertThat(IncidentTransition.between(INVESTIGATING, CANCELLED)).hasValue(IncidentTransition.CANCEL);
    }

    @Test
    void requiresAReasonOnlyToReopenOrCancel() {
        for (IncidentTransition transition : IncidentTransition.values()) {
            assertThat(transition.isReasonRequired()).as(transition.name())
                    .isEqualTo(transition == IncidentTransition.REOPEN || transition == IncidentTransition.CANCEL);
        }
    }

    @Test
    void offersTheActionsThatStartFromEachStatus() {
        assertThat(IncidentTransition.from(OPEN)).containsExactly(IncidentTransition.START_INVESTIGATION,
                IncidentTransition.CANCEL);
        assertThat(IncidentTransition.from(INVESTIGATING)).containsExactly(IncidentTransition.CONFIRM_RESOLUTION,
                IncidentTransition.CANCEL);
        assertThat(IncidentTransition.from(RESOLVED)).containsExactly(IncidentTransition.REOPEN,
                IncidentTransition.CLOSE);
        assertThat(IncidentTransition.from(CLOSED)).isEmpty();
        assertThat(IncidentTransition.from(CANCELLED)).isEmpty();
    }

    @Test
    void allowsDetailEditsOnlyWhileOpenOrInvestigating() {
        assertThat(OPEN.isEditable()).isTrue();
        assertThat(INVESTIGATING.isEditable()).isTrue();
        assertThat(RESOLVED.isEditable()).isFalse();
        assertThat(CLOSED.isEditable()).isFalse();
        assertThat(CANCELLED.isEditable()).isFalse();
    }
}
