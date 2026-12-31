package dev.xiaohanglyu.incidentcopilot.mcp.domain;

import java.util.Locale;
import java.util.Map;

/**
 * Everything secret about a connection. Its text form hides every value, so it is safe in
 * a log line or an exception.
 *
 * @param bearerToken null unless the connection uses a bearer token
 * @param apiKey null unless the connection uses an API key
 * @param username null unless the connection uses basic authentication
 * @param password null unless the connection uses basic authentication
 * @param headerValues the values of secret headers, by header name in lower case
 */
public record McpConnectionSecrets(String bearerToken, String apiKey, String username, String password,
        Map<String, String> headerValues) {

    public McpConnectionSecrets {
        headerValues = Map.copyOf(headerValues);
    }

    /**
     * The value of a secret header, or null if none is stored.
     */
    public String headerValue(String headerName) {
        return headerValues.get(headerName.toLowerCase(Locale.ROOT));
    }

    @Override
    public String toString() {
        return "McpConnectionSecrets[hidden]";
    }
}
