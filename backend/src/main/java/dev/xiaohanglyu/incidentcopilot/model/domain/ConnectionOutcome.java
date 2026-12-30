package dev.xiaohanglyu.incidentcopilot.model.domain;

public enum ConnectionOutcome {

    /**
     * It answered 2xx with a model list.
     */
    CONNECTED,

    /**
     * No connection or answer within the timeout.
     */
    TIMEOUT,

    /**
     * The host could not be resolved, or the connection was refused or reset.
     */
    UNREACHABLE,

    /**
     * It answered 401 or 403.
     */
    AUTHENTICATION_FAILED,

    /**
     * Any other answer, a redirect, or a body that is not a model list.
     */
    PROVIDER_ERROR
}
