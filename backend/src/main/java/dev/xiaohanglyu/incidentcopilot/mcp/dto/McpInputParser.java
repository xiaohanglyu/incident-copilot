package dev.xiaohanglyu.incidentcopilot.mcp.dto;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

import dev.xiaohanglyu.incidentcopilot.authentication.config.ProviderEndpointValidator;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import tools.jackson.databind.JsonNode;

/**
 * The field rules MCP templates and connections share. A broken rule is a 400 whose
 * message never repeats a value, which may be a secret.
 */
final class McpInputParser {

    static final int MAX_NAME_LENGTH = 100;
    static final int MAX_DESCRIPTION_LENGTH = 2_000;
    static final int MAX_URL_LENGTH = 2_048;
    static final int MAX_HEADERS = 20;
    static final int MAX_HEADER_NAME_LENGTH = 100;
    static final int MAX_HEADER_VALUE_LENGTH = 2_000;

    // A header name is an HTTP token (RFC 9110).
    private static final Pattern HEADER_NAME = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]+");

    // Printable ASCII, so a value cannot end its header line and start another.
    private static final Pattern HEADER_VALUE = Pattern.compile("[\\x20-\\x7E]*");

    // Headers that authentication or the HTTP and MCP protocols set, in lower case.
    private static final Set<String> RESERVED_HEADERS = Set.of("authorization", "proxy-authorization", "accept",
            "connection", "content-length", "content-type", "expect", "host", "last-event-id", "te", "trailer",
            "transfer-encoding", "upgrade");
    private static final String RESERVED_HEADER_PREFIX = "mcp-";

    private static final ProviderEndpointValidator ENDPOINT_VALIDATOR = new ProviderEndpointValidator();

    private McpInputParser() {
    }

    static void requireOnlyFields(JsonNode body, Set<String> accepted) {
        if (body == null || !body.isObject()) {
            throw ApiException.invalidRequest("The body must be a JSON object.");
        }
        requireKnownFields(body, accepted);
    }

    static void requireKnownFields(JsonNode body, Set<String> accepted) {
        for (String field : body.propertyNames()) {
            if (!accepted.contains(field)) {
                throw ApiException.invalidRequest("Unknown field: " + field + ".");
            }
        }
    }

    static String parseName(JsonNode value) {
        String name = parseOptionalText(value, "name", MAX_NAME_LENGTH);

        if (name == null) {
            throw ApiException.invalidRequest("name is required.");
        }

        if (name.chars().anyMatch(Character::isISOControl)) {
            throw ApiException.invalidRequest("name must be one line.");
        }
        return name;
    }

    static String parseDescription(JsonNode value) {
        return parseOptionalText(value, "description", MAX_DESCRIPTION_LENGTH);
    }

    // Trimmed text. Absent, null, and blank all mean none.
    static String parseOptionalText(JsonNode value, String field, int maxLength) {
        if (value == null || value.isNull()) {
            return null;
        }

        if (!value.isString()) {
            throw ApiException.invalidRequest(field + " must be a string or null.");
        }

        String text = value.stringValue().strip();

        if (text.length() > maxLength) {
            throw ApiException.invalidRequest(field + " must be at most " + maxLength + " characters.");
        }

        return text.isEmpty() ? null : text;
    }

    // The URL rule is the one identity provider endpoints follow. Nothing is contacted.
    static String parseUrl(JsonNode value, String field) {
        String url = parseOptionalText(value, field, MAX_URL_LENGTH);

        if (url != null && !isSecureEndpoint(url)) {
            throw ApiException.invalidRequest(field + " must be an absolute https URL without credentials or a "
                    + "fragment. Plain http is allowed only for localhost.");
        }
        return url;
    }

    // The headers in the order given. Absent and null mean none.
    static <T> List<T> parseHeaders(JsonNode value, Function<JsonNode, T> parseHeader, Function<T, String> readName) {
        if (value == null || value.isNull()) {
            return List.of();
        }

        if (!value.isArray()) {
            throw ApiException.invalidRequest("headers must be an array.");
        }

        if (value.size() > MAX_HEADERS) {
            throw ApiException.invalidRequest("headers can name at most " + MAX_HEADERS + " headers.");
        }

        List<T> headers = new ArrayList<>();
        Set<String> seenNames = new HashSet<>();
        for (JsonNode element : value) {
            if (!element.isObject()) {
                throw ApiException.invalidRequest("Each header must be a JSON object.");
            }

            T header = parseHeader.apply(element);
            String name = readName.apply(header);

            if (!seenNames.add(name.toLowerCase(Locale.ROOT))) {
                throw ApiException.invalidRequest("Header " + name + " is listed more than once.");
            }
            headers.add(header);
        }
        return List.copyOf(headers);
    }

    static String parseHeaderName(JsonNode value) {
        String name = parseOptionalText(value, "Header name", MAX_HEADER_NAME_LENGTH);

        if (name == null) {
            throw ApiException.invalidRequest("Each header needs a name.");
        }

        if (!HEADER_NAME.matcher(name).matches()) {
            throw ApiException.invalidRequest("Header names may contain only letters, digits, and !#$%&'*+-.^_`|~.");
        }

        String lowerCaseName = name.toLowerCase(Locale.ROOT);

        if (RESERVED_HEADERS.contains(lowerCaseName) || lowerCaseName.startsWith(RESERVED_HEADER_PREFIX)) {
            throw ApiException.invalidRequest(
                    "Header " + name + " is set by authentication or the protocol and cannot be configured.");
        }
        return name;
    }

    static boolean isHeaderValue(String value) {
        return HEADER_VALUE.matcher(value).matches();
    }

    // Absent means not secret.
    static boolean isSecret(JsonNode value) {
        if (value == null) {
            return false;
        }

        if (!value.isBoolean()) {
            throw ApiException.invalidRequest("isSecret must be true or false.");
        }
        return value.booleanValue();
    }

    // Whether a body that names only "enabled" asks for enabled.
    static boolean isEnabled(JsonNode body) {
        requireOnlyFields(body, Set.of("enabled"));

        JsonNode value = body.get("enabled");

        if (value == null || !value.isBoolean()) {
            throw ApiException.invalidRequest("enabled must be true or false.");
        }
        return value.booleanValue();
    }

    static long parsePositiveNumber(JsonNode value, String message) {
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 1) {
            throw ApiException.invalidRequest(message);
        }
        return value.longValue();
    }

    private static boolean isSecureEndpoint(String url) {
        try {
            return ENDPOINT_VALIDATOR.isValid(new URI(url), null);
        } catch (URISyntaxException exception) {
            return false;
        }
    }
}
