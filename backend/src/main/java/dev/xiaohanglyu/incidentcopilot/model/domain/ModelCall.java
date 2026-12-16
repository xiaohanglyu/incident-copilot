package dev.xiaohanglyu.incidentcopilot.model.domain;

import org.jspecify.annotations.NonNull;

import java.util.UUID;

/**
 * One request to a model: the model, the single user message, and who asked in which
 * project. The project and user stay on the server; the provider receives only the
 * prompt.
 *
 * @param projectId the project the call is made in, from the authorized path
 * @param userId the signed-in user, from the session
 */
public record ModelCall(ModelDefinition model, String prompt, UUID projectId, UUID userId) {

    /** Leaves the prompt out, so a logged call never carries chat content. */
    @Override
    public String toString() {
        return "ModelCall[model=" + model.id() + ", projectId=" + projectId + ", userId=" + userId + "]";
    }
}
