package dev.xiaohanglyu.incidentcopilot.mcp.service;

import java.time.Instant;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.exception.AccessErrors;
import dev.xiaohanglyu.incidentcopilot.access.repository.ProjectRepository;
import dev.xiaohanglyu.incidentcopilot.access.security.AccessGuard;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnection;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpServerSettings;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTemplate;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTestOutcome;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpConnectionInput;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpConnectionSummary;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpConnectionView;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpTemplateView;
import dev.xiaohanglyu.incidentcopilot.mcp.exception.McpConnectionErrors;
import dev.xiaohanglyu.incidentcopilot.mcp.repository.McpConnectionRepository;
import dev.xiaohanglyu.incidentcopilot.mcp.repository.McpTemplateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logAfterCommit;
import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logStartAndCompletion;

/**
 * A project's MCP connections (spec 015). A connection can be saved without a test, but
 * enabling it needs a successful test of exactly the settings it has now.
 *
 * <p>Every change holds the connection's row and rechecks the actor inside the
 * transaction. A test contacts the server outside any transaction, and its result counts
 * only if the settings are still the ones it used.
 */
@Service
public class McpConnectionManagement {

    private static final Logger log = LoggerFactory.getLogger(McpConnectionManagement.class);

    private final McpConnectionRepository connectionRepository;
    private final McpTemplateRepository templateRepository;
    private final ProjectRepository projectRepository;
    private final McpServerSettingsResolver settingsResolver;
    private final McpCredentialEncryptor credentialEncryptor;
    private final McpConnectionTester connectionTester;
    private final AccessGuard accessGuard;

    McpConnectionManagement(McpConnectionRepository connectionRepository, McpTemplateRepository templateRepository,
            ProjectRepository projectRepository, McpServerSettingsResolver settingsResolver,
            McpCredentialEncryptor credentialEncryptor, McpConnectionTester connectionTester,
            AccessGuard accessGuard) {
        this.connectionRepository = connectionRepository;
        this.templateRepository = templateRepository;
        this.projectRepository = projectRepository;
        this.settingsResolver = settingsResolver;
        this.credentialEncryptor = credentialEncryptor;
        this.connectionTester = connectionTester;
        this.accessGuard = accessGuard;
    }

    /**
     * The templates a new connection can use, each with its latest version.
     */
    public PageResponse<McpTemplateView> listAvailableTemplates(UUID projectId, PageQuery page) {
        requireProject(projectId);

        PageResponse<McpTemplate> templates = templateRepository.listEnabled(page);
        return new PageResponse<>(templates.content().stream().map(McpTemplateView::createFrom).toList(),
                templates.page(), templates.size(), templates.totalElements(), templates.totalPages());
    }

    public PageResponse<McpConnectionSummary> list(UUID projectId, PageQuery page) {
        requireProject(projectId);

        PageResponse<McpConnection> connections = connectionRepository.list(projectId, page);
        return new PageResponse<>(connections.content().stream().map(McpConnectionSummary::createFrom).toList(),
                connections.page(), connections.size(), connections.totalElements(), connections.totalPages());
    }

    public McpConnectionView get(UUID projectId, UUID connectionId) {
        return McpConnectionView.createFrom(find(projectId, connectionId));
    }

    /**
     * Creates a disabled, untested connection from the latest version of an enabled template.
     */
    @Transactional
    public McpConnectionView create(UUID actorId, UUID projectId, McpConnectionInput.NewConnection newConnection) {
        logStartAndCompletion(log, "MCP connection creation", "actorId={} projectId={}", actorId, projectId);

        accessGuard.require(actorId, Permission.MANAGE_MCP_CONNECTIONS, projectId);
        requireProject(projectId);

        // Held so that no newer version can appear before the connection is saved.
        templateRepository.lockForUpdate(newConnection.templateId());
        McpTemplate template = templateRepository.find(newConnection.templateId()).filter(McpTemplate::enabled)
                .filter(found -> found.latestVersion().versionNumber() == newConnection.templateVersionNumber())
                .orElseThrow(McpConnectionErrors::templateVersionUnavailable);

        McpConnectionInput input = newConnection.input();
        McpServerSettings settings = settingsResolver.resolve(template.latestVersion().authenticationType(),
                input.settings(), null);

        UUID connectionId;
        try {
            connectionId = connectionRepository.insert(projectId, template.id(), newConnection.templateVersionNumber(),
                    input, settings, credentialEncryptor.encrypt(settings.secrets()), actorId);
        } catch (DuplicateKeyException exception) {
            throw McpConnectionErrors.connectionNameExists();
        }

        logAfterCommit(() -> log.info("MCP connection created: actorId={} projectId={} connectionId={}",
                actorId, projectId, connectionId));

        return get(projectId, connectionId);
    }

    /**
     * Replaces the settings. A new name or description keeps the test and the enabled state;
     * any other change disables the connection until its new settings are tested.
     */
    @Transactional
    public McpConnectionView saveEdit(UUID actorId, UUID projectId, UUID connectionId, McpConnectionInput.Edit edit) {
        logStartAndCompletion(log, "MCP connection edit", "actorId={} projectId={} connectionId={}",
                actorId, projectId, connectionId);

        McpConnection connection = lockForChange(actorId, projectId, connectionId);

        try {
            if (!connectionRepository.updateDetails(connectionId, edit.expectedVersion(), edit.input().name(),
                    edit.input().description(), actorId)) {
                throw McpConnectionErrors.connectionVersionConflict();
            }
        } catch (DuplicateKeyException exception) {
            throw McpConnectionErrors.connectionNameExists();
        }

        McpServerSettings stored = settingsResolver.readStored(connection);
        McpServerSettings settings = settingsResolver.resolve(connection.template().authenticationType(),
                edit.input().settings(), stored);
        boolean isConfigurationChanged = !settings.equals(stored);

        if (isConfigurationChanged) {
            connectionRepository.replaceSettings(connectionId, settings,
                    credentialEncryptor.encrypt(settings.secrets()));
        }

        logAfterCommit(() -> log.info(
                "MCP connection saved: actorId={} projectId={} connectionId={} isConfigurationChanged={}",
                actorId, projectId, connectionId, isConfigurationChanged));

        return get(projectId, connectionId);
    }

    /**
     * Asking for the state the connection is already in changes nothing.
     */
    @Transactional
    public McpConnectionView changeEnabled(UUID actorId, UUID projectId, UUID connectionId, boolean enabled) {
        logStartAndCompletion(log, "MCP connection availability change", "actorId={} projectId={} connectionId={}",
                actorId, projectId, connectionId);

        McpConnection connection = lockForChange(actorId, projectId, connectionId);

        if (connection.enabled() == enabled) {
            return McpConnectionView.createFrom(connection);
        }

        if (enabled && !connection.isTestedSuccessfully()) {
            throw McpConnectionErrors.connectionNotTested();
        }
        connectionRepository.updateEnabled(connectionId, enabled, actorId);

        logAfterCommit(() -> log.info(
                "MCP connection availability changed: actorId={} projectId={} connectionId={} enabled={}",
                actorId, projectId, connectionId, enabled));

        return get(projectId, connectionId);
    }

    /**
     * Tests the current settings and records the result. A failure leaves an enabled
     * connection enabled. When a test that started later has already been recorded, its
     * result stands.
     */
    public McpConnectionView testConnection(UUID actorId, UUID projectId, UUID connectionId) {
        log.debug("MCP connection test started: actorId={} projectId={} connectionId={}", actorId, projectId,
                connectionId);

        accessGuard.require(actorId, Permission.MANAGE_MCP_CONNECTIONS, projectId);
        McpConnection connection = find(projectId, connectionId);
        Instant startedAt = Instant.now();
        McpTestOutcome outcome = connectionTester.test(settingsResolver.readStored(connection));

        if (!connectionRepository.recordTest(connectionId, connection.configurationRevision(), startedAt, outcome)) {
            log.info("MCP connection test discarded: actorId={} projectId={} connectionId={}", actorId, projectId,
                    connectionId);
            McpConnection current = find(projectId, connectionId);

            if (current.configurationRevision() != connection.configurationRevision()) {
                throw McpConnectionErrors.settingsChangedDuringTest();
            }
            return McpConnectionView.createFrom(current);
        }

        log.info("MCP connection test recorded: actorId={} projectId={} connectionId={} result={}", actorId,
                projectId, connectionId, outcome.result());

        return get(projectId, connectionId);
    }

    /**
     * Disables the connection, clears its secrets, and hides it. The row stays for the
     * history that refers to it.
     */
    @Transactional
    public void delete(UUID actorId, UUID projectId, UUID connectionId) {
        logStartAndCompletion(log, "MCP connection deletion", "actorId={} projectId={} connectionId={}",
                actorId, projectId, connectionId);

        lockForChange(actorId, projectId, connectionId);
        connectionRepository.softDelete(connectionId, actorId);

        logAfterCommit(() -> log.info("MCP connection deleted: actorId={} projectId={} connectionId={}",
                actorId, projectId, connectionId));
    }

    // Reads the connection only once it is locked, so its settings cannot move on.
    private McpConnection lockForChange(UUID actorId, UUID projectId, UUID connectionId) {
        accessGuard.require(actorId, Permission.MANAGE_MCP_CONNECTIONS, projectId);
        connectionRepository.lockForUpdate(projectId, connectionId);

        return find(projectId, connectionId);
    }

    McpConnection find(UUID projectId, UUID connectionId) {
        return connectionRepository.find(projectId, connectionId)
                .orElseThrow(McpConnectionErrors::connectionNotFound);
    }

    private void requireProject(UUID projectId) {
        projectRepository.find(projectId).orElseThrow(AccessErrors::projectNotFound);
    }
}
