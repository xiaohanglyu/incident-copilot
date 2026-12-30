package dev.xiaohanglyu.incidentcopilot.incident.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The only status changes the server accepts, each offered as one header action. Any
 * other pair, including a change to the current status, is not a transition.
 */
public enum IncidentTransition {

    START_INVESTIGATION(Set.of(IncidentStatus.OPEN), IncidentStatus.INVESTIGATING, false),
    CONFIRM_RESOLUTION(Set.of(IncidentStatus.INVESTIGATING), IncidentStatus.RESOLVED, false),
    REOPEN(Set.of(IncidentStatus.RESOLVED), IncidentStatus.INVESTIGATING, true),
    CLOSE(Set.of(IncidentStatus.RESOLVED), IncidentStatus.CLOSED, false),
    CANCEL(Set.of(IncidentStatus.OPEN, IncidentStatus.INVESTIGATING), IncidentStatus.CANCELLED, true);

    private final Set<IncidentStatus> from;
    private final IncidentStatus to;
    private final boolean isReasonRequired;

    IncidentTransition(Set<IncidentStatus> from, IncidentStatus to, boolean isReasonRequired) {
        this.from = from;
        this.to = to;
        this.isReasonRequired = isReasonRequired;
    }

    public static Optional<IncidentTransition> between(IncidentStatus from, IncidentStatus to) {
        return Arrays.stream(values()).filter(transition -> transition.from.contains(from) && transition.to == to)
                .findFirst();
    }

    /**
     * The transitions that start from this status, in the order the header offers them.
     */
    public static List<IncidentTransition> from(IncidentStatus status) {
        return Arrays.stream(values()).filter(transition -> transition.from.contains(status)).toList();
    }

    public IncidentStatus to() {
        return to;
    }

    public boolean isReasonRequired() {
        return isReasonRequired;
    }
}
