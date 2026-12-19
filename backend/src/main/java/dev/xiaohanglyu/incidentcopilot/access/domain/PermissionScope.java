package dev.xiaohanglyu.incidentcopilot.access.domain;

/**
 * How far a permission reaches for one role.
 *
 * <ul>
 * <li>{@link #ALL}: every project, without membership.</li>
 * <li>{@link #PROJECT}: the project the role is assigned in.</li>
 * <li>{@link #OWN}: an incident the actor is the assigned investigator of.</li>
 * <li>{@link #SHARED}: an incident explicitly shared with the actor.</li>
 * <li>{@link #PUBLISHED}: content that is both shared with the actor and published.</li>
 * </ul>
 */
public enum PermissionScope {
    ALL,
    PROJECT,
    OWN,
    SHARED,
    PUBLISHED
}
