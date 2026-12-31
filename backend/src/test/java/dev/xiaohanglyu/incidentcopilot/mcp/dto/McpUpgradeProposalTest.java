package dev.xiaohanglyu.incidentcopilot.mcp.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpAuthenticationType;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnection;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnectionHeader;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpHeaderDefinition;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpPinnedTemplate;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTemplateVersion;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTestResult;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTransport;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpUpgradeProposal.McpProposedHeader;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Which project settings an upgrade keeps, and what it adds or asks for.
 */
class McpUpgradeProposalTest {

    @Test
    void keepsProjectSettingsAndAddsOnlyHeadersThatAreNew() {
        McpConnection connection = createConnection(McpAuthenticationType.API_KEY,
                List.of(new McpHeaderDefinition("X-Removed", "old", false), new McpHeaderDefinition("X-Org", "a", false)),
                List.of(new McpConnectionHeader("X-Org", "mine", false), new McpConnectionHeader("X-Own", null, true)));

        McpUpgradeProposal proposal = McpUpgradeProposal.createFrom(connection, createVersion(
                McpAuthenticationType.API_KEY, List.of(new McpHeaderDefinition("X-Removed", "old", false),
                        new McpHeaderDefinition("x-org", "b", false), new McpHeaderDefinition("X-Mode", "readonly", false),
                        new McpHeaderDefinition("X-Secret", null, true))));

        assertThat(proposal.version()).isEqualTo(7);
        assertThat(proposal.templateVersionNumber()).isEqualTo(2);
        assertThat(proposal.url()).isEqualTo("https://project.example.com/mcp");
        assertThat(proposal.apiKeyHeaderName()).isEqualTo("X-Key");
        assertThat(proposal.isCredentialEntryRequired()).isFalse();
        assertThat(proposal.headers()).containsExactly(new McpProposedHeader("X-Org", "mine", false, false),
                new McpProposedHeader("X-Own", null, true, true),
                new McpProposedHeader("X-Mode", "readonly", false, false),
                new McpProposedHeader("X-Secret", null, true, false));
    }

    @Test
    void asksForCredentialsWhenTheAuthenticationTypeChanges() {
        McpConnection connection = createConnection(McpAuthenticationType.API_KEY, List.of(), List.of());

        McpUpgradeProposal toBasic = McpUpgradeProposal.createFrom(connection,
                createVersion(McpAuthenticationType.BASIC, List.of()));
        assertThat(toBasic.isCredentialEntryRequired()).isTrue();
        assertThat(toBasic.apiKeyHeaderName()).isNull();
        assertThat(McpUpgradeProposal.createFrom(connection, createVersion(McpAuthenticationType.NONE, List.of()))
                .isCredentialEntryRequired()).isFalse();
    }

    @Test
    void asksForTheValueOfAHeaderThatBecomesSecret() {
        McpConnection connection = createConnection(McpAuthenticationType.NONE, List.of(),
                List.of(new McpConnectionHeader("X-Team", "plain", false)));

        assertThat(McpUpgradeProposal.createFrom(connection, createVersion(McpAuthenticationType.NONE,
                List.of(new McpHeaderDefinition("X-Team", null, true)))).headers())
                .containsExactly(new McpProposedHeader("X-Team", null, true, false));
    }

    private static McpConnection createConnection(McpAuthenticationType authenticationType,
            List<McpHeaderDefinition> suggested, List<McpConnectionHeader> headers) {
        String apiKeyHeaderName = authenticationType == McpAuthenticationType.API_KEY ? "X-Key" : null;
        return new McpConnection(UUID.randomUUID(), UUID.randomUUID(),
                new McpPinnedTemplate(UUID.randomUUID(), "Commits", 1, authenticationType, suggested), 2L, "Commits",
                null, "https://project.example.com/mcp", apiKeyHeaderName, headers, new byte[0], 1, false, null,
                McpTestResult.UNTESTED, null, null, 7, Instant.EPOCH, Instant.EPOCH);
    }

    private static McpTemplateVersion createVersion(McpAuthenticationType authenticationType,
            List<McpHeaderDefinition> headers) {
        return new McpTemplateVersion(2, "New", McpTransport.STREAMABLE_HTTP, "https://default.example.com/mcp",
                authenticationType, headers, null, Instant.EPOCH);
    }
}
