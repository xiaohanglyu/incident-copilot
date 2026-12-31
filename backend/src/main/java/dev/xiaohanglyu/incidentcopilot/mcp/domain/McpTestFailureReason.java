package dev.xiaohanglyu.incidentcopilot.mcp.domain;

/**
 * Why a connection test failed. The description is shown to users, so it holds nothing the
 * server or the network said.
 */
public enum McpTestFailureReason {

    /**
     * The address is not one a project may reach, such as a private network.
     */
    DESTINATION_NOT_ALLOWED("The server's address is not allowed."),

    /**
     * It answered 401 or 403.
     */
    AUTHENTICATION_FAILED("The server rejected the credentials."),

    /**
     * It answered 429.
     */
    RATE_LIMITED("The server is limiting requests."),

    /**
     * It answered with a 5xx status.
     */
    SERVER_ERROR("The server reported an error."),

    /**
     * The host could not be resolved, or the connection was refused or reset.
     */
    UNREACHABLE("The server could not be reached."),

    /**
     * No complete answer within the deadline.
     */
    TIMEOUT("The server did not answer in time."),

    /**
     * Any other answer, a redirect included, or one that is not valid MCP.
     */
    PROTOCOL_ERROR("The server did not answer as an MCP server.");

    private final String description;

    McpTestFailureReason(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }
}
