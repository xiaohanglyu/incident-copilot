package dev.xiaohanglyu.incidentcopilot.investigation.dto;

import java.util.Set;

import tools.jackson.databind.JsonNode;

/**
 * A message in an existing session. The model is the session's own, never the request's.
 *
 * @param prompt the text exactly as submitted, line breaks and surrounding spaces kept
 * @param version the session version the sender saw
 */
public record FollowUpMessageRequest(String prompt, long version) {

    private static final Set<String> FIELDS = Set.of("prompt", "version");

    public static FollowUpMessageRequest from(JsonNode body) {
        MessageInput.requireOnly(body, FIELDS);
        return new FollowUpMessageRequest(MessageInput.requireText(body, "prompt"),
                MessageInput.requireVersion(body, "version"));
    }

    /**
     * Leaves the prompt out, so a logged request never carries chat content.
     */
    @Override
    public String toString() {
        return "FollowUpMessageRequest[version=" + version + "]";
    }
}
