package dev.xiaohanglyu.incidentcopilot.access;

/** What a protected request checks about its user before anything else. */
public record AccountState(AccountStatus status, long sessionVersion) {
}
