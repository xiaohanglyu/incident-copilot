package dev.xiaohanglyu.incidentcopilot.knowledge.exception;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import org.springframework.http.HttpStatus;

/**
 * The knowledge base and document failures of spec 016, with their status and code.
 */
public final class KnowledgeErrors {

    private KnowledgeErrors() {
    }

    public static ApiException knowledgeBaseNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "KNOWLEDGE_BASE_NOT_FOUND", "Knowledge base not found.");
    }

    public static ApiException documentNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "DOCUMENT_NOT_FOUND", "Document not found.");
    }

    public static ApiException documentVersionNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "DOCUMENT_VERSION_NOT_FOUND", "Document version not found.");
    }

    public static ApiException knowledgeBaseNameExists() {
        return new ApiException(HttpStatus.CONFLICT, "KNOWLEDGE_BASE_NAME_ALREADY_EXISTS",
                "Another knowledge base in this project already uses this name.");
    }

    public static ApiException documentTitleExists() {
        return new ApiException(HttpStatus.CONFLICT, "DOCUMENT_TITLE_ALREADY_EXISTS",
                "Another document in this knowledge base already uses this title.");
    }

    public static ApiException staleKnowledgeBaseRevision() {
        return new ApiException(HttpStatus.CONFLICT, "KNOWLEDGE_BASE_REVISION_CONFLICT",
                "Someone else changed this knowledge base. Reload it and try again.");
    }

    public static ApiException staleDocumentRevision() {
        return new ApiException(HttpStatus.CONFLICT, "DOCUMENT_REVISION_CONFLICT",
                "Someone else changed this document's settings. Reload it and try again.");
    }

    public static ApiException staleDraftRevision() {
        return new ApiException(HttpStatus.CONFLICT, "DOCUMENT_DRAFT_REVISION_CONFLICT",
                "Someone else saved this draft. Reload it and try again.");
    }

    public static ApiException draftAlreadyPublished() {
        return new ApiException(HttpStatus.CONFLICT, "DOCUMENT_DRAFT_REVISION_CONFLICT",
                "This document has no unpublished changes. Reload it and try again.");
    }

    public static ApiException draftExists() {
        return new ApiException(HttpStatus.CONFLICT, "DOCUMENT_DRAFT_EXISTS",
                "This document has unpublished changes. Publish them before you roll back.");
    }
}
