package dev.xiaohanglyu.incidentcopilot.mcp.dto;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import tools.jackson.databind.JsonNode;

/**
 * What a connection manager saves: a name, a description, and the server settings. A body
 * may name only the fields its request accepts.
 *
 * @param description null when none was given
 */
public record McpConnectionInput(String name, String description, McpServerSettingsInput settings) {

    private static final String NAME = "name";
    private static final String DESCRIPTION = "description";
    private static final String TEMPLATE_ID = "templateId";
    private static final String TEMPLATE_VERSION_NUMBER = "templateVersionNumber";
    private static final String VERSION = "version";

    private static final Set<String> SETTINGS_FIELDS = Set.of(McpServerSettingsInput.URL,
            McpServerSettingsInput.HEADERS, McpServerSettingsInput.API_KEY_HEADER_NAME,
            McpServerSettingsInput.CREDENTIALS);

    /**
     * A new connection, configured from the template version the user saw.
     */
    public record NewConnection(UUID templateId, long templateVersionNumber, McpConnectionInput input) {
    }

    /**
     * A complete replacement of the settings, based on this version of the connection.
     */
    public record Edit(long expectedVersion, McpConnectionInput input) {
    }

    /**
     * The settings to use with a newer template version.
     */
    public record Upgrade(long expectedVersion, long templateVersionNumber, McpServerSettingsInput settings) {
    }

    public static NewConnection parseNewConnection(JsonNode body) {
        McpInputParser.requireOnlyFields(body,
                addSettingsFields(NAME, DESCRIPTION, TEMPLATE_ID, TEMPLATE_VERSION_NUMBER));

        return new NewConnection(parseTemplateId(body.get(TEMPLATE_ID)),
                parseTemplateVersionNumber(body.get(TEMPLATE_VERSION_NUMBER)), parseInput(body));
    }

    public static Edit parseEdit(JsonNode body) {
        McpInputParser.requireOnlyFields(body, addSettingsFields(NAME, DESCRIPTION, VERSION));

        return new Edit(parseVersion(body.get(VERSION)), parseInput(body));
    }

    public static Upgrade parseUpgrade(JsonNode body) {
        McpInputParser.requireOnlyFields(body, addSettingsFields(VERSION, TEMPLATE_VERSION_NUMBER));

        return new Upgrade(parseVersion(body.get(VERSION)),
                parseTemplateVersionNumber(body.get(TEMPLATE_VERSION_NUMBER)), McpServerSettingsInput.parse(body));
    }

    /**
     * Whether an enable or disable request asks for enabled.
     */
    public static boolean isEnabled(JsonNode body) {
        return McpInputParser.isEnabled(body);
    }

    private static Set<String> addSettingsFields(String... fields) {
        Set<String> accepted = new HashSet<>(SETTINGS_FIELDS);
        accepted.addAll(Set.of(fields));
        return accepted;
    }

    private static McpConnectionInput parseInput(JsonNode body) {
        return new McpConnectionInput(McpInputParser.parseName(body.get(NAME)),
                McpInputParser.parseDescription(body.get(DESCRIPTION)), McpServerSettingsInput.parse(body));
    }

    private static UUID parseTemplateId(JsonNode value) {
        if (value != null && value.isString()) {
            try {
                return UUID.fromString(value.stringValue());
            } catch (IllegalArgumentException exception) {
                // Falls through to the same refusal as a missing ID.
            }
        }
        throw ApiException.invalidRequest("templateId must be the ID of a template.");
    }

    private static long parseTemplateVersionNumber(JsonNode value) {
        return McpInputParser.parsePositiveNumber(value,
                "templateVersionNumber must be the template version you configured.");
    }

    private static long parseVersion(JsonNode value) {
        return McpInputParser.parsePositiveNumber(value, "version must be the version you edited.");
    }
}
