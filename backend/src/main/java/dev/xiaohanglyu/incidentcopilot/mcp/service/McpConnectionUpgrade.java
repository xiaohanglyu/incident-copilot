package dev.xiaohanglyu.incidentcopilot.mcp.service;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.security.AccessGuard;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnection;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpServerSettings;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTemplateVersion;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTestOutcome;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpConnectionInput;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpConnectionView;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpUpgradeProposal;
import dev.xiaohanglyu.incidentcopilot.mcp.exception.McpConnectionErrors;
import dev.xiaohanglyu.incidentcopilot.mcp.repository.McpConnectionRepository;
import dev.xiaohanglyu.incidentcopilot.mcp.repository.McpTemplateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logAfterCommit;
import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logStartAndCompletion;

/**
 * Moves a connection to the latest version of its template. The new settings are tested
 * first, outside any transaction. Only then do the version and the settings change, in one
 * step, if neither the connection's settings nor the available version moved on meanwhile.
 */
@Service
public class McpConnectionUpgrade {

    private static final Logger log = LoggerFactory.getLogger(McpConnectionUpgrade.class);

    private final McpConnectionManagement connectionManagement;
    private final McpConnectionRepository connectionRepository;
    private final McpTemplateRepository templateRepository;
    private final McpServerSettingsResolver settingsResolver;
    private final McpCredentialEncryptor credentialEncryptor;
    private final McpConnectionTester connectionTester;
    private final AccessGuard accessGuard;
    private final TransactionTemplate transactionTemplate;

    McpConnectionUpgrade(McpConnectionManagement connectionManagement, McpConnectionRepository connectionRepository,
            McpTemplateRepository templateRepository, McpServerSettingsResolver settingsResolver,
            McpCredentialEncryptor credentialEncryptor, McpConnectionTester connectionTester,
            AccessGuard accessGuard, TransactionTemplate transactionTemplate) {
        this.connectionManagement = connectionManagement;
        this.connectionRepository = connectionRepository;
        this.templateRepository = templateRepository;
        this.settingsResolver = settingsResolver;
        this.credentialEncryptor = credentialEncryptor;
        this.connectionTester = connectionTester;
        this.accessGuard = accessGuard;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * The settings an upgrade to the available version would start from.
     */
    public McpUpgradeProposal propose(UUID projectId, UUID connectionId) {
        McpConnection connection = connectionManagement.find(projectId, connectionId);

        return McpUpgradeProposal.createFrom(connection, findAvailableVersion(connection));
    }

    /**
     * Keeps the enabled state. Anything but success leaves the connection as it was, its
     * last test result included.
     */
    public McpConnectionView upgrade(UUID actorId, UUID projectId, UUID connectionId,
            McpConnectionInput.Upgrade upgrade) {
        log.debug("MCP connection upgrade started: actorId={} projectId={} connectionId={}", actorId, projectId,
                connectionId);

        accessGuard.require(actorId, Permission.MANAGE_MCP_CONNECTIONS, projectId);
        McpConnection connection = connectionManagement.find(projectId, connectionId);

        if (connection.version() != upgrade.expectedVersion()) {
            throw McpConnectionErrors.connectionVersionConflict();
        }

        McpTemplateVersion target = requireAvailableVersion(connection, upgrade.templateVersionNumber());
        McpServerSettings settings = settingsResolver.resolve(target.authenticationType(), upgrade.settings(),
                settingsResolver.readStored(connection));
        McpTestOutcome outcome = connectionTester.test(settings);

        if (!outcome.isSuccessful()) {
            log.info("MCP connection upgrade refused: actorId={} projectId={} connectionId={} failureReason={}",
                    actorId, projectId, connectionId, outcome.failureReason());
            throw McpConnectionErrors.upgradeTestFailed(outcome.failureReason());
        }

        transactionTemplate.executeWithoutResult(transaction -> commitUpgrade(actorId, connection, target, settings));

        return McpConnectionView.createFrom(connectionManagement.find(projectId, connectionId));
    }

    private void commitUpgrade(UUID actorId, McpConnection tested, McpTemplateVersion target,
            McpServerSettings settings) {
        logStartAndCompletion(log, "MCP connection upgrade commit", "actorId={} projectId={} connectionId={}",
                actorId, tested.projectId(), tested.id());

        accessGuard.require(actorId, Permission.MANAGE_MCP_CONNECTIONS, tested.projectId());
        templateRepository.lockForUpdate(tested.template().templateId());
        connectionRepository.lockForUpdate(tested.projectId(), tested.id());
        McpConnection current = connectionManagement.find(tested.projectId(), tested.id());

        if (current.configurationRevision() != tested.configurationRevision()) {
            throw McpConnectionErrors.settingsChangedDuringTest();
        }
        requireAvailableVersion(current, target.versionNumber());

        connectionRepository.upgrade(current.id(), current.template().templateId(), target.versionNumber(), settings,
                credentialEncryptor.encrypt(settings.secrets()), actorId);

        logAfterCommit(() -> log.info(
                "MCP connection upgraded: actorId={} projectId={} connectionId={} fromVersionNumber={} toVersionNumber={}",
                actorId, current.projectId(), current.id(), current.template().versionNumber(),
                target.versionNumber()));
    }

    private McpTemplateVersion requireAvailableVersion(McpConnection connection, long versionNumber) {
        McpTemplateVersion available = findAvailableVersion(connection);

        if (available.versionNumber() != versionNumber) {
            throw McpConnectionErrors.templateVersionUnavailable();
        }
        return available;
    }

    private McpTemplateVersion findAvailableVersion(McpConnection connection) {
        if (connection.availableVersionNumber() == null) {
            throw McpConnectionErrors.templateVersionUnavailable();
        }

        return templateRepository.find(connection.template().templateId())
                .orElseThrow(McpConnectionErrors::templateVersionUnavailable).latestVersion();
    }
}
