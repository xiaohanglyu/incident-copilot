package dev.xiaohanglyu.incidentcopilot.knowledge.domain;

/**
 * Whether readers can see a document.
 */
public enum DocumentStatus {

    /**
     * Never published, so only document managers can see it.
     */
    DRAFT,

    /**
     * Has a current version, whether or not a draft is waiting beside it.
     */
    PUBLISHED
}
