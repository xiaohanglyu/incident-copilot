package dev.xiaohanglyu.incidentcopilot.mcp.dto;

import java.util.List;
import java.util.Set;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnectionHeader;
import tools.jackson.databind.JsonNode;

/**
 * The server settings a connection manager supplies, before they are matched with the
 * template's authentication type and any stored secrets.
 *
 * @param headers a secret header given without a value has a null one here, which asks to
 *        keep the stored value
 * @param credentials null to keep the stored ones
 */
public record McpServerSettingsInput(String url, List<McpHeaderInput> headers, String apiKeyHeaderName,
        McpCredentialsInput credentials) {

    static final int MAX_CREDENTIAL_LENGTH = 8_000;

    static final String URL = "url";
    static final String HEADERS = "headers";
    static final String API_KEY_HEADER_NAME = "apiKeyHeaderName";
    static final String CREDENTIALS = "credentials";

    private static final String NAME = "name";
    private static final String VALUE = "value";
    private static final String IS_SECRET = "isSecret";
    private static final String BEARER_TOKEN = "bearerToken";
    private static final String API_KEY = "apiKey";
    private static final String USERNAME = "username";
    private static final String PASSWORD = "password";

    /**
     * A header and its value. The text form hides the value.
     *
     * @param value null only for a secret header that keeps its stored value
     */
    public record McpHeaderInput(String name, String value, boolean isSecret) {

        public McpConnectionHeader toHeader() {
            return new McpConnectionHeader(name, isSecret ? null : value, isSecret);
        }

        @Override
        public String toString() {
            return "McpHeaderInput[" + name + "]";
        }
    }

    /**
     * The credentials given, each null when absent. The text form hides them.
     */
    public record McpCredentialsInput(String bearerToken, String apiKey, String username, String password) {

        @Override
        public String toString() {
            return "McpCredentialsInput[hidden]";
        }
    }

    static McpServerSettingsInput parse(JsonNode body) {
        String url = McpInputParser.parseUrl(body.get(URL), URL);

        if (url == null) {
            throw ApiException.invalidRequest("url is required.");
        }

        return new McpServerSettingsInput(url,
                McpInputParser.parseHeaders(body.get(HEADERS), McpServerSettingsInput::parseHeader,
                        McpHeaderInput::name),
                parseApiKeyHeaderName(body.get(API_KEY_HEADER_NAME)), parseCredentials(body.get(CREDENTIALS)));
    }

    private static McpHeaderInput parseHeader(JsonNode element) {
        McpInputParser.requireKnownFields(element, Set.of(NAME, VALUE, IS_SECRET));

        String name = McpInputParser.parseHeaderName(element.get(NAME));
        boolean isSecret = McpInputParser.isSecret(element.get(IS_SECRET));
        String value = McpInputParser.parseOptionalText(element.get(VALUE), VALUE,
                McpInputParser.MAX_HEADER_VALUE_LENGTH);

        if (value == null && !isSecret) {
            throw ApiException.invalidRequest("Header " + name + " needs a value.");
        }

        if (value != null && !McpInputParser.isHeaderValue(value)) {
            throw ApiException.invalidRequest("The value of header " + name + " must be printable ASCII on one line.");
        }
        return new McpHeaderInput(name, value, isSecret);
    }

    private static String parseApiKeyHeaderName(JsonNode value) {
        return value == null || value.isNull() ? null : McpInputParser.parseHeaderName(value);
    }

    private static McpCredentialsInput parseCredentials(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        McpInputParser.requireOnlyFields(value, Set.of(BEARER_TOKEN, API_KEY, USERNAME, PASSWORD));

        String username = parseCredential(value.get(USERNAME), USERNAME);

        if (username != null && username.contains(":")) {
            throw ApiException.invalidRequest("username cannot contain a colon.");
        }

        McpCredentialsInput credentials = new McpCredentialsInput(
                requireHeaderValue(parseCredential(value.get(BEARER_TOKEN), BEARER_TOKEN), BEARER_TOKEN),
                requireHeaderValue(parseCredential(value.get(API_KEY), API_KEY), API_KEY), username,
                parseCredential(value.get(PASSWORD), PASSWORD));

        return credentials.equals(new McpCredentialsInput(null, null, null, null)) ? null : credentials;
    }

    // Kept exactly as given, spaces included: a password may start or end with one.
    private static String parseCredential(JsonNode value, String field) {
        if (value == null || value.isNull()) {
            return null;
        }

        if (!value.isString()) {
            throw ApiException.invalidRequest(field + " must be a string or null.");
        }

        String credential = value.stringValue();

        if (credential.length() > MAX_CREDENTIAL_LENGTH) {
            throw ApiException.invalidRequest(field + " must be at most " + MAX_CREDENTIAL_LENGTH + " characters.");
        }

        if (credential.chars().anyMatch(Character::isISOControl)) {
            throw ApiException.invalidRequest(field + " must be one line.");
        }

        return credential.isEmpty() ? null : credential;
    }

    private static String requireHeaderValue(String credential, String field) {
        if (credential != null && (credential.isBlank() || !McpInputParser.isHeaderValue(credential))) {
            throw ApiException.invalidRequest(field + " must be printable ASCII on one line.");
        }
        return credential;
    }
}
