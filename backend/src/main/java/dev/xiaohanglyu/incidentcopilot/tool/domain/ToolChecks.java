package dev.xiaohanglyu.incidentcopilot.tool.domain;

import jakarta.validation.GroupSequence;
import jakarta.validation.groups.Default;

/**
 * Check size limits before running regular expressions against untrusted strings.
 */
@GroupSequence({Default.class, ToolChecks.Syntax.class})
public interface ToolChecks {
    interface Syntax {}

    // JSON Schema searches, whereas Bean Validation matches the entire value.
    String NON_SPACE = "\\S";
    String CONTAINS_TEXT = "(?Us).*" + NON_SPACE + ".*";
}
