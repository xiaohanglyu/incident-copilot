package dev.xiaohanglyu.incidentcopilot.tool.builtin;

import java.util.HashMap;
import java.util.Map;

final class IncidentParameters {
    static final String INCIDENT_ID = "The incident ID, as returned by search_incidents.";
    static final String PAGE = "The zero-based page. Defaults to 0.";
    static final String SIZE = "Results per page, from 1 to 100. Defaults to 10.";
    static final int FIRST_PAGE = 0;
    static final int MIN_SIZE = 1;
    static final int MAX_SIZE = 100;

    private IncidentParameters() {}

    static Map<String, String> page(Integer page, Integer size) {
        Map<String, String> parameters = new HashMap<>();
        if (page != null) {
            parameters.put("page", page.toString());
        }
        if (size != null) {
            parameters.put("size", size.toString());
        }
        return parameters;
    }
}
