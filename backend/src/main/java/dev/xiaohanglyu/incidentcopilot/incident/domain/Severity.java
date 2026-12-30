package dev.xiaohanglyu.incidentcopilot.incident.domain;

/**
 * How bad an incident is, from {@link #SEV1}, the worst, to {@link #SEV4}.
 */
public enum Severity {

    /**
     * A core function is down for most users, or data is at risk.
     */
    SEV1,

    /**
     * A major function is degraded for many users.
     */
    SEV2,

    /**
     * Part of the service is degraded, or a few users are affected.
     */
    SEV3,

    /**
     * Little or no user impact.
     */
    SEV4
}
