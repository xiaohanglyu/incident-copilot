package dev.xiaohanglyu.incidentcopilot.mcp.service;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.security.AccessGuard;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTemplate;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTemplateVersion;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpTemplateInput;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpTemplateSummary;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpTemplateVersionView;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpTemplateView;
import dev.xiaohanglyu.incidentcopilot.mcp.exception.McpTemplateErrors;
import dev.xiaohanglyu.incidentcopilot.mcp.repository.McpTemplateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logAfterCommit;
import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logAfterCompletion;

/**
 * Global MCP templates (spec 015). Saving an edit appends an immutable version; enabling,
 * disabling and deleting never do. A deleted template is treated as if it never existed,
 * while its versions stay in the database.
 *
 * <p>Every change to a template holds its row and rechecks the actor inside the
 * transaction. None of it contacts an MCP server.
 */
@Service
public class McpTemplateManagement {

    private static final Logger log = LoggerFactory.getLogger(McpTemplateManagement.class);

    private final McpTemplateRepository templateRepository;
    private final AccessGuard accessGuard;

    McpTemplateManagement(McpTemplateRepository templateRepository, AccessGuard accessGuard) {
        this.templateRepository = templateRepository;
        this.accessGuard = accessGuard;
    }

    public PageResponse<McpTemplateSummary> list(PageQuery page) {
        PageResponse<McpTemplate> templates = templateRepository.list(page);
        return new PageResponse<>(templates.content().stream().map(McpTemplateSummary::from).toList(),
                templates.page(), templates.size(), templates.totalElements(), templates.totalPages());
    }

    public McpTemplateView get(UUID templateId) {
        return McpTemplateView.from(find(templateId));
    }

    /** A page of the template's versions, newest first. */
    public PageResponse<McpTemplateVersionView> listVersions(UUID templateId, PageQuery page) {
        find(templateId);

        PageResponse<McpTemplateVersion> versions = templateRepository.listVersions(templateId, page);
        return new PageResponse<>(versions.content().stream().map(McpTemplateVersionView::from).toList(),
                versions.page(), versions.size(), versions.totalElements(), versions.totalPages());
    }

    /** Creates an enabled template at version 1. */
    @Transactional
    public McpTemplateView create(UUID actorId, McpTemplateInput input) {
        log.debug("MCP template creation started: actorId={}", actorId);
        logAfterCompletion(outcome -> log.debug(
                "MCP template creation finished: actorId={} outcome={}",
                actorId, outcome));

        accessGuard.require(actorId, Permission.MANAGE_TOOL_INTEGRATIONS, null);
        UUID templateId;
        try {
            templateId = templateRepository.insert(input.name());
        } catch (DuplicateKeyException exception) {
            throw McpTemplateErrors.nameExists();
        }
        templateRepository.appendVersion(templateId, 1, input, actorId);

        logAfterCommit(() -> log.info(
                "MCP template created: actorId={} templateId={}",
                actorId, templateId));

        return get(templateId);
    }

    /** Appends a version with the new settings, if the actor edited the latest one. */
    @Transactional
    public McpTemplateView saveEdit(UUID actorId, UUID templateId, McpTemplateInput.Edit edit) {
        log.debug("MCP template edit started: actorId={} templateId={}", actorId, templateId);
        logAfterCompletion(outcome -> log.debug(
                "MCP template edit finished: actorId={} templateId={} outcome={}",
                actorId, templateId, outcome));

        McpTemplate template = lockForChange(actorId, templateId);
        long latestVersionNumber = template.latestVersion().versionNumber();
        if (edit.expectedVersionNumber() != latestVersionNumber) {
            throw McpTemplateErrors.versionConflict();
        }

        try {
            templateRepository.updateName(templateId, edit.input().name());
        } catch (DuplicateKeyException exception) {
            throw McpTemplateErrors.nameExists();
        }
        long newVersionNumber = latestVersionNumber + 1;
        templateRepository.appendVersion(templateId, newVersionNumber, edit.input(), actorId);

        logAfterCommit(() -> log.info(
                "MCP template version saved: actorId={} templateId={} versionNumber={}",
                actorId, templateId, newVersionNumber));

        return get(templateId);
    }

    /** Asking for the state the template is already in changes nothing. */
    @Transactional
    public McpTemplateView changeEnabled(UUID actorId, UUID templateId, boolean enabled) {
        log.debug("MCP template availability change started: actorId={} templateId={}", actorId, templateId);
        logAfterCompletion(outcome -> log.debug(
                "MCP template availability change finished: actorId={} templateId={} outcome={}",
                actorId, templateId, outcome));

        McpTemplate template = lockForChange(actorId, templateId);
        if (template.enabled() == enabled) {
            return McpTemplateView.from(template);
        }
        templateRepository.updateEnabled(templateId, enabled);

        logAfterCommit(() -> log.info(
                "MCP template availability changed: actorId={} templateId={} enabled={}",
                actorId, templateId, enabled));

        return get(templateId);
    }

    @Transactional
    public void delete(UUID actorId, UUID templateId) {
        log.debug("MCP template deletion started: actorId={} templateId={}", actorId, templateId);
        logAfterCompletion(outcome -> log.debug(
                "MCP template deletion finished: actorId={} templateId={} outcome={}",
                actorId, templateId, outcome));

        lockForChange(actorId, templateId);
        templateRepository.softDelete(templateId);

        logAfterCommit(() -> log.info(
                "MCP template deleted: actorId={} templateId={}",
                actorId, templateId));
    }

    /** Reads the template only once it is locked, so its latest version cannot move on. */
    private McpTemplate lockForChange(UUID actorId, UUID templateId) {
        accessGuard.require(actorId, Permission.MANAGE_TOOL_INTEGRATIONS, null);
        if (!templateRepository.lock(templateId)) {
            throw McpTemplateErrors.templateNotFound();
        }
        return find(templateId);
    }

    private McpTemplate find(UUID templateId) {
        return templateRepository.find(templateId).orElseThrow(McpTemplateErrors::templateNotFound);
    }
}
