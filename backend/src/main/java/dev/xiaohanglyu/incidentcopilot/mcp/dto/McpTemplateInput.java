package dev.xiaohanglyu.incidentcopilot.mcp.dto;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import dev.xiaohanglyu.incidentcopilot.authentication.config.ProviderEndpointValidator;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpAuthenticationType;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpHeaderDefinition;
import tools.jackson.databind.JsonNode;

/**
 * The settings an admin gives a template, checked and normalized. A body may name only the
 * fields its request accepts, so a mistyped field is a 400 rather than silently ignored.
 *
 * @param description null when none was given
 * @param defaultUrl null when none was given
 */
public record McpTemplateInput(String name, String description, String defaultUrl,
        McpAuthenticationType authenticationType, List<McpHeaderDefinition> headers) {

    static final int MAX_NAME_LENGTH = 100;
    static final int MAX_DESCRIPTION_LENGTH = 2_000;
    static final int MAX_URL_LENGTH = 2_048;
    static final int MAX_HEADERS = 20;
    static final int MAX_HEADER_NAME_LENGTH = 100;
    static final int MAX_HEADER_VALUE_LENGTH = 2_000;

    private static final String NAME = "name";
    private static final String DESCRIPTION = "description";
    private static final String DEFAULT_URL = "defaultUrl";
    private static final String AUTHENTICATION_TYPE = "authenticationType";
    private static final String HEADERS = "headers";
    private static final String VERSION_NUMBER = "versionNumber";
    private static final String ENABLED = "enabled";
    private static final String DEFAULT_VALUE = "defaultValue";
    private static final String IS_SECRET = "isSecret";

    private static final Set<String> CREATE_FIELDS = Set.of(NAME, DESCRIPTION, DEFAULT_URL, AUTHENTICATION_TYPE,
            HEADERS);
    private static final Set<String> EDIT_FIELDS = Set.of(NAME, DESCRIPTION, DEFAULT_URL, AUTHENTICATION_TYPE,
            HEADERS, VERSION_NUMBER);
    private static final Set<String> HEADER_FIELDS = Set.of(NAME, DEFAULT_VALUE, IS_SECRET);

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

    /**
     * A new template: name and authentication type required, everything else optional.
     */
    public static McpTemplateInput parseNewTemplate(JsonNode body) {
        requireOnlyFields(body, CREATE_FIELDS);

        return parseSettings(body);
    }

    /**
     * A complete replacement of the settings, based on the version the admin edited.
     */
    public static Edit parseEdit(JsonNode body) {
        requireOnlyFields(body, EDIT_FIELDS);

        return new Edit(parseVersionNumber(body.get(VERSION_NUMBER)), parseSettings(body));
    }

    /**
     * Whether an enable or disable request asks for enabled.
     */
    public static boolean isEnabled(JsonNode body) {
        requireOnlyFields(body, Set.of(ENABLED));

        JsonNode value = body.get(ENABLED);

        if (value == null || !value.isBoolean()) {
            throw ApiException.invalidRequest("enabled must be true or false.");
        }
        return value.booleanValue();
    }

    /**
     * New settings and the version number they replace.
     */
    public record Edit(long expectedVersionNumber, McpTemplateInput input) {
    }

    private static McpTemplateInput parseSettings(JsonNode body) {
        return new McpTemplateInput(parseName(body.get(NAME)),
                parseOptionalText(body.get(DESCRIPTION), DESCRIPTION, MAX_DESCRIPTION_LENGTH),
                parseDefaultUrl(body.get(DEFAULT_URL)), parseAuthenticationType(body.get(AUTHENTICATION_TYPE)),
                parseHeaders(body.get(HEADERS)));
    }

    private static void requireOnlyFields(JsonNode body, Set<String> accepted) {
        if (body == null || !body.isObject()) {
            throw ApiException.invalidRequest("The body must be a JSON object.");
        }
        requireKnownFields(body, accepted);
    }

    private static void requireKnownFields(JsonNode body, Set<String> accepted) {
        for (String field : body.propertyNames()) {
            if (!accepted.contains(field)) {
                throw ApiException.invalidRequest("Unknown field: " + field + ".");
            }
        }
    }

    private static String parseName(JsonNode value) {
        String name = parseOptionalText(value, NAME, MAX_NAME_LENGTH);

        if (name == null) {
            throw ApiException.invalidRequest("name is required.");
        }

        if (name.chars().anyMatch(Character::isISOControl)) {
            throw ApiException.invalidRequest("name must be one line.");
        }
        return name;
    }

    // Trimmed text. Absent, null, and blank all mean none.
    private static String parseOptionalText(JsonNode value, String field, int maxLength) {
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
    private static String parseDefaultUrl(JsonNode value) {
        String url = parseOptionalText(value, DEFAULT_URL, MAX_URL_LENGTH);

        if (url != null && !isSecureEndpoint(url)) {
            throw ApiException.invalidRequest("defaultUrl must be an absolute https URL without credentials or a "
                    + "fragment. Plain http is allowed only for localhost.");
        }
        return url;
    }

    private static boolean isSecureEndpoint(String url) {
        try {
            return ENDPOINT_VALIDATOR.isValid(new URI(url), null);
        } catch (URISyntaxException exception) {
            return false;
        }
    }

    private static McpAuthenticationType parseAuthenticationType(JsonNode value) {
        if (value != null && value.isString()) {
            for (McpAuthenticationType type : McpAuthenticationType.values()) {
                if (type.name().equals(value.stringValue())) {
                    return type;
                }
            }
        }
        throw ApiException.invalidRequest("authenticationType must be NONE, BEARER_TOKEN, API_KEY, or BASIC.");
    }

    private static long parseVersionNumber(JsonNode value) {
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 1) {
            throw ApiException.invalidRequest("versionNumber must be the version you edited.");
        }
        return value.longValue();
    }

    // The headers in the order given. Absent and null mean none.
    private static List<McpHeaderDefinition> parseHeaders(JsonNode value) {
        if (value == null || value.isNull()) {
            return List.of();
        }

        if (!value.isArray()) {
            throw ApiException.invalidRequest("headers must be an array.");
        }

        if (value.size() > MAX_HEADERS) {
            throw ApiException.invalidRequest("headers can name at most " + MAX_HEADERS + " headers.");
        }

        List<McpHeaderDefinition> headers = new ArrayList<>();
        Set<String> seenNames = new HashSet<>();
        for (JsonNode element : value) {
            McpHeaderDefinition header = parseHeader(element);

            if (!seenNames.add(header.name().toLowerCase(Locale.ROOT))) {
                throw ApiException.invalidRequest("Header " + header.name() + " is listed more than once.");
            }
            headers.add(header);
        }
        return List.copyOf(headers);
    }

    private static McpHeaderDefinition parseHeader(JsonNode element) {
        if (!element.isObject()) {
            throw ApiException.invalidRequest("Each header must be a JSON object.");
        }
        requireKnownFields(element, HEADER_FIELDS);

        String name = parseHeaderName(element.get(NAME));
        boolean isSecret = isSecret(element.get(IS_SECRET));
        String defaultValue = parseOptionalText(element.get(DEFAULT_VALUE), DEFAULT_VALUE, MAX_HEADER_VALUE_LENGTH);

        if (defaultValue == null) {
            return new McpHeaderDefinition(name, null, isSecret);
        }

        // The messages name the header and never repeat the value, which may be a secret.
        if (isSecret) {
            throw ApiException.invalidRequest("Header " + name + " is secret, so it cannot have a default value.");
        }

        if (!HEADER_VALUE.matcher(defaultValue).matches()) {
            throw ApiException.invalidRequest(
                    "The default value of header " + name + " must be printable ASCII on one line.");
        }
        return new McpHeaderDefinition(name, defaultValue, false);
    }

    private static String parseHeaderName(JsonNode value) {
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

    // Absent means not secret.
    private static boolean isSecret(JsonNode value) {
        if (value == null) {
            return false;
        }

        if (!value.isBoolean()) {
            throw ApiException.invalidRequest("isSecret must be true or false.");
        }
        return value.booleanValue();
    }
}
