package dev.xiaohanglyu.incidentcopilot.knowledge.domain;

import java.util.List;

/**
 * What a document says and how it is described.
 *
 * @param description an optional summary, or null for none
 * @param tags distinct free-form labels, possibly none
 * @param body Markdown exactly as written, possibly empty
 */
public record DocumentContent(String title, String description, DocumentType type, List<String> tags, String body) {

    public DocumentContent {
        tags = List.copyOf(tags);
    }
}
