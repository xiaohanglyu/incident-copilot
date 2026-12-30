package dev.xiaohanglyu.incidentcopilot.model.domain;

import java.util.Objects;

/**
 * One earlier message of a conversation, sent to the model before the new prompt.
 *
 * @param role who wrote it
 * @param content its text exactly as stored
 */
public record ConversationTurn(TurnRole role, String content) {

    public ConversationTurn {
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(content, "content");
    }

    public enum TurnRole {
        USER,
        ASSISTANT
    }

    /**
     * Leaves the content out, so a logged turn never carries chat content.
     */
    @Override
    public String toString() {
        return "ConversationTurn[role=" + role + "]";
    }
}
