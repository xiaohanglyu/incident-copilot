package dev.xiaohanglyu.incidentcopilot.tool.builtin;

import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;

final class IncidentParameters {
    static final String INCIDENT_ID = "The incident ID, as returned by search_incidents.";
    static final String PAGE = "The zero-based page. Defaults to 0.";
    static final String SIZE = "Results per page, from 1 to 100. Defaults to 10.";
    static final int FIRST_PAGE = 0;
    static final int MIN_SIZE = 1;
    static final int MAX_SIZE = 100;

    private IncidentParameters() {}

    static PageQuery page(Integer page, Integer size) {
        return new PageQuery(page == null ? FIRST_PAGE : page, size == null ? PageQuery.DEFAULT_SIZE : size);
    }
}
