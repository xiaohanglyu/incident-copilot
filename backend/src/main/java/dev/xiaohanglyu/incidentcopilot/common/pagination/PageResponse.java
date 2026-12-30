package dev.xiaohanglyu.incidentcopilot.common.pagination;

import java.util.List;

/**
 * One page of a list. A page past the end has no content but still reports the totals.
 */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

    public static <T> PageResponse<T> of(List<T> content, PageQuery query, long totalElements) {
        int totalPages = (int) ((totalElements + query.size() - 1) / query.size());
        return new PageResponse<>(List.copyOf(content), query.page(), query.size(), totalElements, totalPages);
    }

    /**
     * Slices a list that is already complete, filtered, and sorted.
     */
    public static <T> PageResponse<T> slice(List<T> all, PageQuery query) {
        long from = Math.min(query.offset(), all.size());
        long to = Math.min(from + query.size(), all.size());
        return of(all.subList((int) from, (int) to), query, all.size());
    }
}
