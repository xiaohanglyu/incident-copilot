package dev.xiaohanglyu.incidentcopilot.tool.domain;

/**
 * What a tool's required permission is checked against when the tool runs.
 */
public enum ToolPermissionTarget {

    /**
     * The incident of the investigation that calls the tool.
     */
    CURRENT_INCIDENT,

    /**
     * Each incident the tool returns, in the current investigation's project.
     */
    RETURNED_INCIDENTS
}
