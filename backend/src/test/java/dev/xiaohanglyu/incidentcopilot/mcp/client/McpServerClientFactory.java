package dev.xiaohanglyu.incidentcopilot.mcp.client;

import java.util.Base64;

import dev.xiaohanglyu.incidentcopilot.mcp.config.McpConnectionTestProperties;
import dev.xiaohanglyu.incidentcopilot.mcp.config.McpProperties;

/**
 * Builds the client for tests outside this package that run without Spring.
 */
public final class McpServerClientFactory {

    private McpServerClientFactory() {
    }

    public static McpServerClient create(McpConnectionTestProperties properties, boolean allowPrivateDestinations) {
        return new McpServerClient(createDestinationValidator(allowPrivateDestinations), properties);
    }

    public static McpDestinationValidator createDestinationValidator(boolean allowPrivateDestinations) {
        return new McpDestinationValidator(
                new McpProperties(Base64.getEncoder().encodeToString(new byte[32]), allowPrivateDestinations));
    }
}
