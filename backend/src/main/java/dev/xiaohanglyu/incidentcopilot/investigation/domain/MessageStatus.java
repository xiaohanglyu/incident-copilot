package dev.xiaohanglyu.incidentcopilot.investigation.domain;

/**
 * Where an investigation message stands. A user's message is always {@link #COMPLETE}. A
 * reply starts {@link #PENDING} and ends exactly once: {@link #COMPLETE} with the model's
 * text, {@link #FAILED} when the provider failed or the deadline passed, or
 * {@link #INTERRUPTED} when the sender lost write access or the investigation ended.
 */
public enum MessageStatus {
    PENDING,
    COMPLETE,
    FAILED,
    INTERRUPTED
}
