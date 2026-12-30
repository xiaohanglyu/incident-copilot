package dev.xiaohanglyu.incidentcopilot.common.pagination;

import java.util.Map;
import java.util.Set;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;

/**
 * Offset pagination from query parameters: zero-based {@code page}, default 0, and
 * {@code size} from 1 to 100, default 10. Any other parameter must be one the endpoint
 * names; an unknown one is a client error rather than a silently ignored filter.
 */
public record PageQuery(int page, int size) {

    public static final int DEFAULT_SIZE = 10;
    static final int MAX_SIZE = 100;

    public PageQuery {
        if (page < 0) {
            throw ApiException.invalidRequest("page must be 0 or greater.");
        }

        if (size < 1 || size > MAX_SIZE) {
            throw ApiException.invalidRequest("size must be between 1 and " + MAX_SIZE + ".");
        }
    }

    public static PageQuery from(Map<String, String> parameters, Set<String> allowedFilters) {
        for (String name : parameters.keySet()) {
            if (!name.equals("page") && !name.equals("size") && !allowedFilters.contains(name)) {
                throw ApiException.invalidRequest("Unknown query parameter: " + name + ".");
            }
        }
        int page = parseInt(parameters.get("page"), 0, "page");
        int size = parseInt(parameters.get("size"), DEFAULT_SIZE, "size");
        return new PageQuery(page, size);
    }

    public long offset() {
        return (long) page * size;
    }

    private static int parseInt(String value, int defaultValue, String name) {
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            throw ApiException.invalidRequest(name + " must be a whole number.");
        }
    }
}
