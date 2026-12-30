package dev.xiaohanglyu.incidentcopilot.access.domain;

import java.util.UUID;

/**
 * What an access decision needs to know about the target, taken from stored
 * relationships, never from the request.
 *
 * <p>Feature 003 has no incidents yet; it supplies these facts in tests. The features
 * that add incidents, sharing, and publication look them up and pass them in.
 *
 * @param projectId the owning project, or null when it could not be resolved
 * @param projectStatus that project's status, or null when it could not be resolved
 * @param investigatorId the incident's assigned investigator, or null for none
 * @param isSharedWithActor whether the incident is explicitly shared with the actor
 * @param isPublished whether the content is published
 */
public record ResourceFacts(UUID projectId, AccountStatus projectStatus, UUID investigatorId,
        boolean isSharedWithActor, boolean isPublished) {

    /**
     * For a permission that is not about any one project.
     */
    public static ResourceFacts platform() {
        return new ResourceFacts(null, null, null, false, false);
    }

    public static ResourceFacts project(UUID projectId, AccountStatus projectStatus) {
        return new ResourceFacts(projectId, projectStatus, null, false, false);
    }

    public static ResourceFacts incident(UUID projectId, AccountStatus projectStatus, UUID investigatorId,
            boolean isSharedWithActor, boolean isPublished) {
        return new ResourceFacts(projectId, projectStatus, investigatorId, isSharedWithActor, isPublished);
    }
}
