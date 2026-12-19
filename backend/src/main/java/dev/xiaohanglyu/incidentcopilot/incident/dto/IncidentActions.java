package dev.xiaohanglyu.incidentcopilot.incident.dto;

import java.util.List;

import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentTransition;

/**
 * The changes the current user may make to an incident in its current status.
 *
 * @param canEditDetails whether they may correct the reported details
 * @param transitions the lifecycle actions to show in the header; empty for a reader
 * @param canViewInvestigationHistory whether they may read the incident's investigation conversations
 * @param canSendInvestigationMessage whether they may send an investigation message now, as the
 *        assigned investigator in OPEN or INVESTIGATING
 */
public record IncidentActions(boolean canEditDetails, List<Action> transitions, boolean canViewInvestigationHistory,
        boolean canSendInvestigationMessage) {

    public IncidentActions {
        transitions = List.copyOf(transitions);
    }

    /**
     * One header action.
     *
     * @param blockedBy why the action cannot be taken yet, such as
     *        {@code POSTMORTEM_REVIEW_REQUIRED}, or null when it can
     */
    public record Action(IncidentTransition name, IncidentStatus targetStatus, boolean isReasonRequired,
            String blockedBy) {
    }
}
