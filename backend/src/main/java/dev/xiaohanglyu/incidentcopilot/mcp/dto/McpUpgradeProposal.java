package dev.xiaohanglyu.incidentcopilot.mcp.dto;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpAuthenticationType;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnection;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnectionHeader;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpHeaderDefinition;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTemplateVersion;

/**
 * The settings an upgrade starts from: the project's own, completed with what the newer
 * template version adds.
 *
 * @param version the version of the connection the proposal was made from
 * @param isCredentialEntryRequired whether the user must enter credentials, because the
 *        authentication type changed
 */
public record McpUpgradeProposal(long version, long templateVersionNumber, String templateDescription, String url,
        McpAuthenticationType authenticationType, boolean isCredentialEntryRequired, String apiKeyHeaderName,
        List<McpProposedHeader> headers) {

    /**
     * @param value null when the user must enter one, or when a stored secret is kept
     * @param hasStoredValue whether a stored secret is kept if the user enters nothing
     */
    public record McpProposedHeader(String name, String value, boolean isSecret, boolean hasStoredValue) {
    }

    public static McpUpgradeProposal createFrom(McpConnection connection, McpTemplateVersion target) {
        McpAuthenticationType currentType = connection.template().authenticationType();
        boolean hasNewType = currentType != target.authenticationType();

        return new McpUpgradeProposal(connection.version(), target.versionNumber(), target.description(),
                connection.url(), target.authenticationType(),
                hasNewType && target.authenticationType() != McpAuthenticationType.NONE,
                hasNewType ? null : connection.apiKeyHeaderName(), proposeHeaders(connection, target));
    }

    // The project's headers stay. A header the pinned version already suggested and the
    // project left out is not brought back.
    private static List<McpProposedHeader> proposeHeaders(McpConnection connection, McpTemplateVersion target) {
        List<McpProposedHeader> proposed = new ArrayList<>();
        for (McpConnectionHeader header : connection.headers()) {
            boolean becomesSecret = !header.isSecret() && findDefinition(target.headers(), header.name())
                    .map(McpHeaderDefinition::isSecret).orElse(false);
            proposed.add(new McpProposedHeader(header.name(), becomesSecret ? null : header.value(),
                    header.isSecret() || becomesSecret, header.isSecret()));
        }

        for (McpHeaderDefinition definition : target.headers()) {
            boolean isKnown = findDefinition(connection.template().headers(), definition.name()).isPresent()
                    || connection.headers().stream().anyMatch(header -> header.name().equalsIgnoreCase(definition.name()));

            if (!isKnown) {
                proposed.add(new McpProposedHeader(definition.name(), definition.defaultValue(),
                        definition.isSecret(), false));
            }
        }
        return List.copyOf(proposed);
    }

    private static Optional<McpHeaderDefinition> findDefinition(List<McpHeaderDefinition> definitions, String name) {
        return definitions.stream().filter(definition -> definition.name().equalsIgnoreCase(name)).findFirst();
    }
}
