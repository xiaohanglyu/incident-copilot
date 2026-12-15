package dev.xiaohanglyu.incidentcopilot.access.service;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.domain.Role;
import dev.xiaohanglyu.incidentcopilot.access.domain.RoleScope;
import dev.xiaohanglyu.incidentcopilot.access.dto.AddMemberRequest;
import dev.xiaohanglyu.incidentcopilot.access.dto.CreateProjectRequest;
import dev.xiaohanglyu.incidentcopilot.access.dto.MemberIdentifier;
import dev.xiaohanglyu.incidentcopilot.access.dto.MemberView;
import dev.xiaohanglyu.incidentcopilot.access.dto.ProjectView;
import dev.xiaohanglyu.incidentcopilot.access.dto.RequestValues;
import dev.xiaohanglyu.incidentcopilot.access.exception.AccessErrors;
import dev.xiaohanglyu.incidentcopilot.access.repository.AccessLock;
import dev.xiaohanglyu.incidentcopilot.access.repository.AccountRepository;
import dev.xiaohanglyu.incidentcopilot.access.repository.ProjectRepository;
import dev.xiaohanglyu.incidentcopilot.access.security.AccessGuard;
import dev.xiaohanglyu.incidentcopilot.access.security.AccessPolicy;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * Projects and their membership. Admins create projects and change their status; admins
 * and the project's owners edit metadata and manage members.
 *
 * <p>Writes take {@link AccessLock} and recheck the actor inside the transaction, as
 * {@link UserAdministration} does. A project is created with its owners atomically, so a
 * failed owner check leaves no project behind.
 */
@Service
public class ProjectAdministration {

    private static final Set<String> METADATA_FIELDS = Set.of("name", "description");

    private final ProjectRepository projectRepository;
    private final AccountRepository accountRepository;
    private final AccessLock accessLock;
    private final AccessGuard accessGuard;

    ProjectAdministration(ProjectRepository projectRepository, AccountRepository accountRepository,
            AccessLock accessLock, AccessGuard accessGuard) {
        this.projectRepository = projectRepository;
        this.accountRepository = accountRepository;
        this.accessLock = accessLock;
        this.accessGuard = accessGuard;
    }

    @Transactional
    public ProjectView create(UUID actorId, CreateProjectRequest request) {
        String name = RequestValues.projectName(request.name());
        String description = RequestValues.description(request.description());
        List<UUID> ownerIds = distinctOwnerIds(request.ownerIds());
        accessLock.acquire();
        accessGuard.require(actorId, Permission.MANAGE_PROJECTS, null);
        if (ownerIds.contains(actorId)) {
            throw AccessErrors.selfModification();
        }
        for (UUID ownerId : ownerIds) {
            AccountStatus status = accountRepository.findStatus(ownerId).orElseThrow(AccessErrors::userNotFound);
            if (status == AccountStatus.DISABLED) {
                throw AccessErrors.userDisabledConflict();
            }
        }
        if (projectRepository.isNameTaken(name)) {
            throw AccessErrors.projectNameExists();
        }
        ProjectView project;
        try {
            project = projectRepository.create(name, description, actorId);
        } catch (DuplicateKeyException exception) {
            throw AccessErrors.projectNameExists();
        }
        for (UUID ownerId : ownerIds) {
            projectRepository.replaceMemberRoles(project.id(), ownerId, Set.of(Role.PROJECT_OWNER));
        }
        return project;
    }

    /** Admins see every project; anyone else sees the active projects they hold a role in. */
    public PageResponse<ProjectView> list(UUID actorId, Map<String, String> parameters) {
        PageQuery page = PageQuery.from(parameters, Set.of());
        if (AccessPolicy.isAllowedEverywhere(accessGuard.grantsOf(actorId), Permission.VIEW_PROJECT)) {
            return projectRepository.listAll(page);
        }
        return projectRepository.listActiveMemberships(actorId, page);
    }

    public ProjectView find(UUID projectId) {
        return projectRepository.find(projectId).orElseThrow(AccessErrors::projectNotFound);
    }

    @Transactional
    public ProjectView updateMetadata(UUID actorId, UUID projectId, JsonNode body) {
        MetadataChange change = MetadataChange.from(body);
        accessLock.acquire();
        ProjectView project = find(projectId);
        accessGuard.require(actorId, Permission.MANAGE_PROJECT_METADATA, projectId);
        String name = change.name() == null ? project.name() : change.name();
        String description = change.hasDescription() ? change.description() : project.description();
        if (projectRepository.isNameTakenByAnother(name, projectId)) {
            throw AccessErrors.projectNameExists();
        }
        try {
            projectRepository.updateMetadata(projectId, name, description);
        } catch (DuplicateKeyException exception) {
            throw AccessErrors.projectNameExists();
        }
        return find(projectId);
    }

    @Transactional
    public void changeStatus(UUID actorId, UUID projectId, String statusValue) {
        AccountStatus status = RequestValues.status(statusValue);
        accessLock.acquire();
        ProjectView project = find(projectId);
        accessGuard.require(actorId, Permission.MANAGE_PROJECTS, null);
        if (status == project.status()) {
            return;
        }
        if (status == AccountStatus.ACTIVE && !projectRepository.hasActiveOwner(projectId)) {
            throw AccessErrors.lastActiveProjectOwner();
        }
        projectRepository.updateStatus(projectId, status);
    }

    public PageResponse<MemberView> listMembers(UUID projectId, Map<String, String> parameters) {
        PageQuery page = PageQuery.from(parameters, Set.of());
        find(projectId);
        return projectRepository.listMembers(projectId, page);
    }

    /**
     * Adds a user who is not yet a member, found by exact email or user ID. The lookup
     * happens only after the actor's permission for this project is confirmed, and it never
     * reveals which accounts matched. It never changes an existing member's roles.
     */
    @Transactional
    public MemberView addMember(UUID actorId, UUID projectId, AddMemberRequest request) {
        MemberIdentifier identifier = MemberIdentifier.of(request.email(), request.userId());
        Set<Role> roles = RequestValues.roles(request.roles(), RoleScope.PROJECT, false);
        accessLock.acquire();
        find(projectId);
        accessGuard.require(actorId, Permission.MANAGE_PROJECT_MEMBERS, projectId);
        UUID userId = resolveUser(identifier);
        AccountStatus userStatus = accountRepository.findStatus(userId).orElseThrow(AccessErrors::userNotFound);
        if (actorId.equals(userId)) {
            throw AccessErrors.selfModification();
        }
        if (!projectRepository.findMemberRoles(projectId, userId).isEmpty()) {
            throw AccessErrors.alreadyProjectMember();
        }
        if (userStatus == AccountStatus.DISABLED) {
            throw AccessErrors.userDisabledConflict();
        }
        projectRepository.replaceMemberRoles(projectId, userId, roles);
        return projectRepository.findMember(projectId, userId).orElseThrow();
    }

    @Transactional
    public void replaceMemberRoles(UUID actorId, UUID projectId, UUID userId, List<String> roleCodes) {
        Set<Role> roles = RequestValues.roles(roleCodes, RoleScope.PROJECT, false);
        accessLock.acquire();
        ProjectView project = find(projectId);
        accessGuard.require(actorId, Permission.MANAGE_PROJECT_MEMBERS, projectId);
        AccountStatus userStatus = accountRepository.findStatus(userId).orElseThrow(AccessErrors::userNotFound);
        if (actorId.equals(userId)) {
            throw AccessErrors.selfModification();
        }
        Set<Role> currentRoles = projectRepository.findMemberRoles(projectId, userId);
        if (currentRoles.isEmpty() && userStatus == AccountStatus.DISABLED) {
            throw AccessErrors.userDisabledConflict();
        }
        if (!roles.contains(Role.PROJECT_OWNER)) {
            requireAnotherActiveOwner(project, userId, userStatus, currentRoles);
        }
        projectRepository.replaceMemberRoles(projectId, userId, roles);
    }

    @Transactional
    public void removeMember(UUID actorId, UUID projectId, UUID userId) {
        accessLock.acquire();
        ProjectView project = find(projectId);
        accessGuard.require(actorId, Permission.MANAGE_PROJECT_MEMBERS, projectId);
        AccountStatus userStatus = accountRepository.findStatus(userId).orElseThrow(AccessErrors::userNotFound);
        if (actorId.equals(userId)) {
            throw AccessErrors.selfModification();
        }
        Set<Role> currentRoles = projectRepository.findMemberRoles(projectId, userId);
        if (currentRoles.isEmpty()) {
            // Not a member of this project: the IDs do not belong together.
            throw AccessErrors.userNotFound();
        }
        requireAnotherActiveOwner(project, userId, userStatus, currentRoles);
        projectRepository.removeMember(projectId, userId);
    }

    private UUID resolveUser(MemberIdentifier identifier) {
        return switch (identifier) {
            case MemberIdentifier.ByUserId(UUID userId) -> userId;
            case MemberIdentifier.ByEmail(String email) -> {
                List<UUID> matches = accountRepository.findIdsByEmail(email);
                if (matches.isEmpty()) {
                    throw AccessErrors.userNotFound();
                }
                if (matches.size() > 1) {
                    throw AccessErrors.ambiguousEmail();
                }
                yield matches.getFirst();
            }
        };
    }

    /** An active project must keep an active owner when this user stops being one. */
    private void requireAnotherActiveOwner(ProjectView project, UUID userId, AccountStatus userStatus,
            Set<Role> currentRoles) {
        boolean isActiveOwner = userStatus == AccountStatus.ACTIVE && currentRoles.contains(Role.PROJECT_OWNER);
        if (isActiveOwner && project.status() == AccountStatus.ACTIVE
                && !projectRepository.hasActiveOwnerOtherThan(project.id(), userId)) {
            throw AccessErrors.lastActiveProjectOwner();
        }
    }

    private static List<UUID> distinctOwnerIds(List<UUID> ownerIds) {
        if (ownerIds == null || ownerIds.isEmpty()) {
            throw ApiException.invalidRequest("ownerIds must name at least one owner.");
        }
        Set<UUID> seen = new HashSet<>();
        for (UUID ownerId : ownerIds) {
            if (ownerId == null || !seen.add(ownerId)) {
                throw ApiException.invalidRequest("ownerIds must be distinct user IDs.");
            }
        }
        return List.copyOf(ownerIds);
    }

    /** A metadata PATCH: name and description, each optional, at least one present. */
    private record MetadataChange(String name, boolean hasDescription, String description) {

        static MetadataChange from(JsonNode body) {
            if (body == null || !body.isObject()) {
                throw ApiException.invalidRequest("The body must be a JSON object.");
            }
            for (String field : body.propertyNames()) {
                if (!METADATA_FIELDS.contains(field)) {
                    throw ApiException.invalidRequest("Unknown field: " + field + ".");
                }
            }
            if (!body.has("name") && !body.has("description")) {
                throw ApiException.invalidRequest("Send name, description, or both.");
            }
            String name = null;
            if (body.has("name")) {
                JsonNode value = body.get("name");
                name = RequestValues.projectName(value.isString() ? value.stringValue() : null);
            }
            String description = null;
            if (body.has("description")) {
                JsonNode value = body.get("description");
                if (!value.isNull() && !value.isString()) {
                    throw ApiException.invalidRequest("description must be a string or null.");
                }
                description = value.isNull() ? null : RequestValues.description(value.stringValue());
            }
            return new MetadataChange(name, body.has("description"), description);
        }
    }
}
