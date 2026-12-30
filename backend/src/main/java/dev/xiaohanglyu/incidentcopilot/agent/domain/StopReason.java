package dev.xiaohanglyu.incidentcopilot.agent.domain;

public enum StopReason {

    /**
     * The available information supports the answer.
     */
    COMPLETED,

    /**
     * The evidence is insufficient and no useful check remains.
     */
    INCONCLUSIVE,

    MAX_CONSECUTIVE_FAILURES,
    MAX_TOOL_CALLS,
    MAX_ROUNDS,

    /**
     * Stop, a disconnect, or the sender losing the right to continue.
     */
    CANCELLED,

    /**
     * The overall deadline passed.
     */
    TIMEOUT,

    /**
     * The provider, the model's final outcome, or execution storage failed.
     */
    FAILED
}
