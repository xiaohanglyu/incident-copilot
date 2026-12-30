package dev.xiaohanglyu.incidentcopilot.common.logging;

public enum TransactionOutcome {

    COMMITTED,
    ROLLED_BACK,

    /**
     * The database never confirmed the commit or the rollback, for example after a lost connection.
     */
    UNKNOWN
}
