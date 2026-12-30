package dev.xiaohanglyu.incidentcopilot.model.domain;

import java.util.List;
import java.util.UUID;

/**
 * One request to a model: the model, any system prompt, the messages before the new one,
 * the new user message, and who asked in which project. The project and user stay on the
 * server; the provider receives only the system prompt, the turns, and the prompt.
 *
 * @param systemPrompt instructions sent first as a system message, or null for none, as in
 *        Project Chat
 * @param earlierTurns the messages before the prompt, oldest first; empty for Project Chat
 * @param projectId the project the call is made in, from the authorized path
 * @param userId the signed-in user, from the session
 */
public record ModelCall(ModelDefinition model, String systemPrompt, List<ConversationTurn> earlierTurns,
        String prompt, UUID projectId, UUID userId) {

    public ModelCall {
        earlierTurns = List.copyOf(earlierTurns);
    }

    /**
     * A single prompt with no earlier turns, as Project Chat sends it.
     */
    public ModelCall(ModelDefinition model, String prompt, UUID projectId, UUID userId) {
        this(model, null, List.of(), prompt, projectId, userId);
    }

    /**
     * Leaves the prompts and turns out, so a logged call never carries chat content.
     */
    @Override
    public String toString() {
        return "ModelCall[model=" + model.id() + ", systemPrompt=" + (systemPrompt != null) + ", earlierTurns="
                + earlierTurns.size() + ", projectId=" + projectId + ", userId=" + userId + "]";
    }
}
