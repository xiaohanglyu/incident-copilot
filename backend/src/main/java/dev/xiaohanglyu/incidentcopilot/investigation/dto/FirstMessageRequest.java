package dev.xiaohanglyu.incidentcopilot.investigation.dto;

import java.util.Set;

import tools.jackson.databind.JsonNode;

/**
 * The first message of an incident's default session, with the model chosen for it.
 *
 * @param prompt the text exactly as submitted, line breaks and surrounding spaces kept
 * @param incidentVersion the incident version the sender saw
 */
public record FirstMessageRequest(String modelId, String prompt, long incidentVersion) {

    private static final Set<String> FIELDS = Set.of("modelId", "prompt", "incidentVersion");

    public static FirstMessageRequest from(JsonNode body) {
        MessageInput.requireOnly(body, FIELDS);
        return new FirstMessageRequest(MessageInput.requireText(body, "modelId"),
                MessageInput.requireText(body, "prompt"), MessageInput.requireVersion(body, "incidentVersion"));
    }

    /**
     * Leaves the prompt out, so a logged request never carries chat content.
     */
    @Override
    public String toString() {
        return "FirstMessageRequest[modelId=" + modelId + ", incidentVersion=" + incidentVersion + "]";
    }
}
