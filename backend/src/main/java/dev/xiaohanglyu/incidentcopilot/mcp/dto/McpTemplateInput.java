package dev.xiaohanglyu.incidentcopilot.mcp.dto;

import java.util.List;
import java.util.Set;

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

    private static final String NAME = "name";
    private static final String DESCRIPTION = "description";
    private static final String DEFAULT_URL = "defaultUrl";
    private static final String AUTHENTICATION_TYPE = "authenticationType";
    private static final String HEADERS = "headers";
    private static final String VERSION_NUMBER = "versionNumber";
    private static final String DEFAULT_VALUE = "defaultValue";
    private static final String IS_SECRET = "isSecret";

    private static final Set<String> CREATE_FIELDS = Set.of(NAME, DESCRIPTION, DEFAULT_URL, AUTHENTICATION_TYPE,
            HEADERS);
    private static final Set<String> EDIT_FIELDS = Set.of(NAME, DESCRIPTION, DEFAULT_URL, AUTHENTICATION_TYPE,
            HEADERS, VERSION_NUMBER);
    private static final Set<String> HEADER_FIELDS = Set.of(NAME, DEFAULT_VALUE, IS_SECRET);

    /**
     * A new template: name and authentication type required, everything else optional.
     */
    public static McpTemplateInput parseNewTemplate(JsonNode body) {
        McpInputParser.requireOnlyFields(body, CREATE_FIELDS);

        return parseSettings(body);
    }

    /**
     * A complete replacement of the settings, based on the version the admin edited.
     */
    public static Edit parseEdit(JsonNode body) {
        McpInputParser.requireOnlyFields(body, EDIT_FIELDS);

        return new Edit(parseVersionNumber(body.get(VERSION_NUMBER)), parseSettings(body));
    }

    /**
     * Whether an enable or disable request asks for enabled.
     */
    public static boolean isEnabled(JsonNode body) {
        return McpInputParser.isEnabled(body);
    }

    /**
     * New settings and the version number they replace.
     */
    public record Edit(long expectedVersionNumber, McpTemplateInput input) {
    }

    private static McpTemplateInput parseSettings(JsonNode body) {
        return new McpTemplateInput(McpInputParser.parseName(body.get(NAME)),
                McpInputParser.parseDescription(body.get(DESCRIPTION)),
                McpInputParser.parseUrl(body.get(DEFAULT_URL), DEFAULT_URL),
                parseAuthenticationType(body.get(AUTHENTICATION_TYPE)), parseHeaders(body.get(HEADERS)));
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
        return McpInputParser.parsePositiveNumber(value, "versionNumber must be the version you edited.");
    }

    private static List<McpHeaderDefinition> parseHeaders(JsonNode value) {
        return McpInputParser.parseHeaders(value, McpTemplateInput::parseHeader, McpHeaderDefinition::name);
    }

    private static McpHeaderDefinition parseHeader(JsonNode element) {
        McpInputParser.requireKnownFields(element, HEADER_FIELDS);

        String name = McpInputParser.parseHeaderName(element.get(NAME));
        boolean isSecret = McpInputParser.isSecret(element.get(IS_SECRET));
        String defaultValue = McpInputParser.parseOptionalText(element.get(DEFAULT_VALUE), DEFAULT_VALUE,
                McpInputParser.MAX_HEADER_VALUE_LENGTH);

        if (defaultValue == null) {
            return new McpHeaderDefinition(name, null, isSecret);
        }

        // The messages name the header and never repeat the value, which may be a secret.
        if (isSecret) {
            throw ApiException.invalidRequest("Header " + name + " is secret, so it cannot have a default value.");
        }

        if (!McpInputParser.isHeaderValue(defaultValue)) {
            throw ApiException.invalidRequest(
                    "The default value of header " + name + " must be printable ASCII on one line.");
        }
        return new McpHeaderDefinition(name, defaultValue, false);
    }
}
