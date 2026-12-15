package dev.xiaohanglyu.incidentcopilot.access;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.AccessViews.UserDetail;
import dev.xiaohanglyu.incidentcopilot.access.AccessViews.UserSummary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin management of accounts: search, global roles, and status. OIDC-managed names,
 * emails, and identities are never changed here.
 *
 * <p>Every write takes {@link AccessLock}, then rechecks the actor and the invariants:
 * nobody changes their own roles or status, an active admin always remains, and no
 * active project loses its last active owner.
 */
@Service
class UserAdministration {

    private final AccountRepository accountRepository;
    private final AccessLock accessLock;
    private final AccessGuard accessGuard;

    UserAdministration(AccountRepository accountRepository, AccessLock accessLock, AccessGuard accessGuard) {
        this.accountRepository = accountRepository;
        this.accessLock = accessLock;
        this.accessGuard = accessGuard;
    }

    PageResponse<UserSummary> search(Map<String, String> parameters) {
        PageQuery page = PageQuery.from(parameters, UserSearch.FILTERS);
        return accountRepository.search(UserSearch.from(parameters), page);
    }

    UserDetail findDetail(UUID userId) {
        return accountRepository.findDetail(userId).orElseThrow(AccessErrors::userNotFound);
    }

    @Transactional
    public void replaceGlobalRoles(UUID actorId, UUID userId, List<String> roleCodes) {
        Set<Role> roles = RequestValues.roles(roleCodes, RoleScope.GLOBAL, true);
        accessLock.acquire();
        accessGuard.require(actorId, Permission.MANAGE_USERS_AND_ROLES, null);
        accountRepository.findStatus(userId).orElseThrow(AccessErrors::userNotFound);
        if (actorId.equals(userId)) {
            throw AccessErrors.selfModification();
        }
        if (!roles.contains(Role.ADMIN) && accountRepository.isActiveAdmin(userId)
                && !accountRepository.hasOtherActiveAdmin(userId)) {
            throw AccessErrors.lastActiveAdmin();
        }
        accountRepository.replaceGlobalRoles(userId, roles);
    }

    @Transactional
    public void changeStatus(UUID actorId, UUID userId, String statusValue) {
        AccountStatus status = RequestValues.status(statusValue);
        accessLock.acquire();
        accessGuard.require(actorId, Permission.MANAGE_USERS_AND_ROLES, null);
        AccountStatus currentStatus = accountRepository.findStatus(userId).orElseThrow(AccessErrors::userNotFound);
        if (actorId.equals(userId)) {
            throw AccessErrors.selfModification();
        }
        if (status == currentStatus) {
            return;
        }
        if (status == AccountStatus.ACTIVE) {
            accountRepository.enable(userId);
            return;
        }
        if (accountRepository.isActiveAdmin(userId) && !accountRepository.hasOtherActiveAdmin(userId)) {
            throw AccessErrors.lastActiveAdmin();
        }
        if (accountRepository.isLastActiveOwnerOfAnyProject(userId)) {
            throw AccessErrors.lastActiveProjectOwner();
        }
        accountRepository.disable(userId, actorId);
    }
}
