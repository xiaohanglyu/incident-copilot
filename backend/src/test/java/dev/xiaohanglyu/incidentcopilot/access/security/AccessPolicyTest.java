package dev.xiaohanglyu.incidentcopilot.access.security;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.Grants;
import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.domain.PermissionScope;
import dev.xiaohanglyu.incidentcopilot.access.domain.ResourceFacts;
import dev.xiaohanglyu.incidentcopilot.access.domain.Role;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The permission matrix of spec 003 section 3.2, and the decisions it leads to with
 * representative facts. Incidents, sharing, and publication do not exist yet, so the
 * facts are supplied here as later features will supply them.
 */
class AccessPolicyTest {

    private static final UUID ACTOR = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID SOMEONE_ELSE = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID COMMERCE = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID BILLING = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

    /**
     * One row per permission, columns as in the spec: admin, owner, on-call, stakeholder.
     */
    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
            "MANAGE_USERS_AND_ROLES,     ALL, -,       -,       -",
            "MANAGE_PROJECTS,            ALL, -,       -,       -",
            "VIEW_PROJECT,               ALL, PROJECT, PROJECT, PROJECT",
            "MANAGE_PROJECT_METADATA,    ALL, PROJECT, -,       -",
            "MANAGE_PROJECT_MEMBERS,     ALL, PROJECT, -,       -",
            "VIEW_DOCUMENTS,             ALL, PROJECT, PROJECT, -",
            "MANAGE_DOCUMENTS,           ALL, PROJECT, -,       -",
            "MANAGE_SKILLS,              ALL, PROJECT, -,       -",
            "VIEW_INCIDENT,              ALL, PROJECT, PROJECT, SHARED",
            "VIEW_REPORT,                ALL, PROJECT, PROJECT, SHARED",
            "CREATE_INCIDENT,            ALL, PROJECT, PROJECT, -",
            "START_INVESTIGATION,        OWN, OWN,     OWN,     -",
            "CONTINUE_INVESTIGATION,     OWN, OWN,     OWN,     -",
            "VIEW_INVESTIGATION_HISTORY, ALL, PROJECT, OWN,     -",
            "VIEW_RAW_EVIDENCE,          ALL, PROJECT, OWN,     -",
            "APPROVE_ACTION,             OWN, OWN,     OWN,     -",
            "GENERATE_POSTMORTEM,        OWN, OWN,     OWN,     -",
            "MANAGE_INCIDENT_STATUS,     ALL, PROJECT, OWN,     -",
            "MANAGE_STAKEHOLDER_ACCESS,  ALL, PROJECT, -,       -",
            "REVIEW_POSTMORTEM,          ALL, PROJECT, OWN,     PUBLISHED",
            "MANAGE_TOOL_INTEGRATIONS,   ALL, -,       -,       -",
            "MANAGE_MCP_CONNECTIONS,     ALL, PROJECT, -,       -",
            "VIEW_TOOL_REGISTRY,         ALL, -,       -,       -",
            "VIEW_PROJECT_TOOLS,         ALL, PROJECT, PROJECT, -",
            "MANAGE_MODEL_CONFIGURATION, ALL, -,       -,       -",
            "VIEW_AUDIT_LOGS,            ALL, -,       -,       -",
            "MANAGE_FAULT_LAB,           ALL, -,       -,       -" })
    void definesEachPermissionExactlyAsTheSpecMatrix(Permission permission, PermissionScope admin,
            PermissionScope owner, PermissionScope onCall, PermissionScope stakeholder) {
        assertThat(PermissionMatrix.scopeOf(Role.ADMIN, permission)).hasValue(admin);
        assertThat(PermissionMatrix.scopeOf(Role.PROJECT_OWNER, permission)).isEqualTo(Optional.ofNullable(owner));
        assertThat(PermissionMatrix.scopeOf(Role.ON_CALL_ENGINEER, permission)).isEqualTo(Optional.ofNullable(onCall));
        assertThat(PermissionMatrix.scopeOf(Role.STAKEHOLDER, permission))
                .isEqualTo(Optional.ofNullable(stakeholder));
    }

    @ParameterizedTest
    @EnumSource(Permission.class)
    void grantsNothingToAUserWithoutRoles(Permission permission) {
        Grants noRoles = new Grants(ACTOR, Set.of(), Map.of());

        assertThat(AccessPolicy.isAllowed(noRoles, permission, ownIncidentIn(COMMERCE))).isFalse();
        assertThat(AccessPolicy.isAllowed(noRoles, permission, ResourceFacts.platform())).isFalse();
    }

    @Test
    void letsAnAdminManageAnyProjectWithoutMembership() {
        Grants admin = new Grants(ACTOR, Set.of(Role.ADMIN), Map.of());

        assertThat(AccessPolicy.isAllowed(admin, Permission.MANAGE_PROJECT_MEMBERS, activeProject(BILLING))).isTrue();
        assertThat(AccessPolicy.isAllowed(admin, Permission.VIEW_RAW_EVIDENCE, othersIncidentIn(BILLING))).isTrue();
        assertThat(AccessPolicy.isAllowed(admin, Permission.MANAGE_USERS_AND_ROLES, ResourceFacts.platform())).isTrue();
    }

    @Test
    void refusesAnAdminApprovingAnActionOnAnotherInvestigatorsIncident() {
        Grants admin = new Grants(ACTOR, Set.of(Role.ADMIN), Map.of());

        assertThat(AccessPolicy.isAllowed(admin, Permission.APPROVE_ACTION, othersIncidentIn(COMMERCE))).isFalse();
        assertThat(AccessPolicy.isAllowed(admin, Permission.CONTINUE_INVESTIGATION, othersIncidentIn(COMMERCE)))
                .isFalse();
        assertThat(AccessPolicy.isAllowed(admin, Permission.APPROVE_ACTION, ownIncidentIn(COMMERCE))).isTrue();
    }

    @Test
    void authorizesAProjectWideIncidentWithNoIdentifiedService() {
        Grants onCall = new Grants(ACTOR, Set.of(), Map.of(COMMERCE, Set.of(Role.ON_CALL_ENGINEER)));
        // Facts name only the project; no service is part of the decision.
        ResourceFacts projectWideIncident = ResourceFacts.incident(COMMERCE, AccountStatus.ACTIVE, null, false, false);

        assertThat(AccessPolicy.isAllowed(onCall, Permission.VIEW_INCIDENT, projectWideIncident)).isTrue();
        assertThat(AccessPolicy.isAllowed(onCall, Permission.CREATE_INCIDENT, activeProject(COMMERCE))).isTrue();
    }

    @Test
    void keepsAnOwnersRightsInsideTheirOwnProject() {
        Grants ownerOfCommerceStakeholderInBilling = new Grants(ACTOR, Set.of(),
                Map.of(COMMERCE, Set.of(Role.PROJECT_OWNER), BILLING, Set.of(Role.STAKEHOLDER)));

        assertThat(AccessPolicy.isAllowed(ownerOfCommerceStakeholderInBilling, Permission.MANAGE_PROJECT_MEMBERS,
                activeProject(COMMERCE))).isTrue();
        assertThat(AccessPolicy.isAllowed(ownerOfCommerceStakeholderInBilling, Permission.MANAGE_PROJECT_MEMBERS,
                activeProject(BILLING))).isFalse();
        assertThat(AccessPolicy.isAllowed(ownerOfCommerceStakeholderInBilling, Permission.VIEW_RAW_EVIDENCE,
                sharedIncidentIn(BILLING, true))).isFalse();
        assertThat(AccessPolicy.isAllowed(ownerOfCommerceStakeholderInBilling, Permission.VIEW_RAW_EVIDENCE,
                othersIncidentIn(COMMERCE))).isTrue();
    }

    @Test
    void showsAStakeholderOnlySharedIncidentsAndSharedPublishedPostmortems() {
        Grants stakeholder = new Grants(ACTOR, Set.of(), Map.of(BILLING, Set.of(Role.STAKEHOLDER)));

        assertThat(AccessPolicy.isAllowed(stakeholder, Permission.VIEW_INCIDENT, othersIncidentIn(BILLING))).isFalse();
        assertThat(AccessPolicy.isAllowed(stakeholder, Permission.VIEW_INCIDENT, sharedIncidentIn(BILLING, false)))
                .isTrue();
        assertThat(AccessPolicy.isAllowed(stakeholder, Permission.REVIEW_POSTMORTEM, sharedIncidentIn(BILLING, false)))
                .isFalse();
        assertThat(AccessPolicy.isAllowed(stakeholder, Permission.REVIEW_POSTMORTEM, sharedIncidentIn(BILLING, true)))
                .isTrue();
        assertThat(AccessPolicy.isAllowed(stakeholder, Permission.REVIEW_POSTMORTEM,
                ResourceFacts.incident(BILLING, AccountStatus.ACTIVE, SOMEONE_ELSE, false, true))).isFalse();
        assertThat(AccessPolicy.isAllowed(stakeholder, Permission.VIEW_INVESTIGATION_HISTORY,
                sharedIncidentIn(BILLING, true))).isFalse();
    }

    @Test
    void limitsAnOnCallEngineerToTheIncidentsTheyInvestigate() {
        Grants onCall = new Grants(ACTOR, Set.of(), Map.of(COMMERCE, Set.of(Role.ON_CALL_ENGINEER)));

        assertThat(AccessPolicy.isAllowed(onCall, Permission.VIEW_RAW_EVIDENCE, ownIncidentIn(COMMERCE))).isTrue();
        assertThat(AccessPolicy.isAllowed(onCall, Permission.VIEW_RAW_EVIDENCE, othersIncidentIn(COMMERCE))).isFalse();
        assertThat(AccessPolicy.isAllowed(onCall, Permission.MANAGE_INCIDENT_STATUS, othersIncidentIn(COMMERCE)))
                .isFalse();
        assertThat(AccessPolicy.isAllowed(onCall, Permission.START_INVESTIGATION,
                ResourceFacts.incident(COMMERCE, AccountStatus.ACTIVE, null, false, false))).isFalse();
    }

    @Test
    void combinesRolesHeldInTheSameProject() {
        Grants stakeholderAndOnCall = new Grants(ACTOR, Set.of(),
                Map.of(COMMERCE, Set.of(Role.STAKEHOLDER, Role.ON_CALL_ENGINEER)));

        assertThat(AccessPolicy.isAllowed(stakeholderAndOnCall, Permission.CREATE_INCIDENT, activeProject(COMMERCE))).isTrue();
        assertThat(AccessPolicy.isAllowed(stakeholderAndOnCall, Permission.VIEW_INCIDENT, othersIncidentIn(COMMERCE))).isTrue();
    }

    @Test
    void neverGrantsAPlatformPermissionThroughAProjectRole() {
        Grants owner = new Grants(ACTOR, Set.of(), Map.of(COMMERCE, Set.of(Role.PROJECT_OWNER)));

        assertThat(AccessPolicy.isAllowed(owner, Permission.MANAGE_USERS_AND_ROLES, activeProject(COMMERCE))).isFalse();
        assertThat(AccessPolicy.isAllowed(owner, Permission.MANAGE_PROJECTS, ResourceFacts.platform())).isFalse();
    }

    @Test
    void deniesEveryoneWhenTheProjectCannotBeResolved() {
        Grants admin = new Grants(ACTOR, Set.of(Role.ADMIN), Map.of());
        Grants owner = new Grants(ACTOR, Set.of(), Map.of(COMMERCE, Set.of(Role.PROJECT_OWNER)));

        assertThat(AccessPolicy.isAllowed(admin, Permission.VIEW_INCIDENT, ResourceFacts.platform())).isFalse();
        assertThat(AccessPolicy.isAllowed(owner, Permission.VIEW_PROJECT, ResourceFacts.project(COMMERCE, null)))
                .isFalse();
    }

    @Test
    void blocksOperationsInADisabledProjectAndLeavesMaintenanceToAdmins() {
        Grants owner = new Grants(ACTOR, Set.of(), Map.of(COMMERCE, Set.of(Role.PROJECT_OWNER)));
        Grants admin = new Grants(ACTOR, Set.of(Role.ADMIN), Map.of());
        ResourceFacts disabledProject = ResourceFacts.project(COMMERCE, AccountStatus.DISABLED);
        ResourceFacts incidentInDisabledProject = ResourceFacts.incident(COMMERCE, AccountStatus.DISABLED, ACTOR, true,
                true);

        assertThat(AccessPolicy.isAllowed(owner, Permission.VIEW_PROJECT, disabledProject)).isFalse();
        assertThat(AccessPolicy.isAllowed(owner, Permission.VIEW_INCIDENT, incidentInDisabledProject)).isFalse();
        assertThat(AccessPolicy.isAllowed(admin, Permission.VIEW_PROJECT, disabledProject)).isTrue();
        assertThat(AccessPolicy.isAllowed(admin, Permission.MANAGE_PROJECT_MEMBERS, disabledProject)).isTrue();
        assertThat(AccessPolicy.isAllowed(admin, Permission.MANAGE_DOCUMENTS, disabledProject)).isTrue();
        assertThat(AccessPolicy.isAllowed(owner, Permission.MANAGE_DOCUMENTS, disabledProject)).isFalse();
        assertThat(AccessPolicy.isAllowed(admin, Permission.CREATE_INCIDENT, disabledProject)).isFalse();
        assertThat(AccessPolicy.isAllowed(admin, Permission.APPROVE_ACTION, incidentInDisabledProject)).isFalse();
    }

    @Test
    void treatsOnlyAGlobalAllGrantAsValidEverywhere() {
        assertThat(AccessPolicy.isAllowedEverywhere(new Grants(ACTOR, Set.of(Role.ADMIN), Map.of()),
                Permission.VIEW_PROJECT)).isTrue();
        assertThat(AccessPolicy.isAllowedEverywhere(new Grants(ACTOR, Set.of(Role.ADMIN), Map.of()),
                Permission.APPROVE_ACTION)).isFalse();
        assertThat(AccessPolicy.isAllowedEverywhere(
                new Grants(ACTOR, Set.of(), Map.of(COMMERCE, Set.of(Role.PROJECT_OWNER))), Permission.VIEW_PROJECT))
                .isFalse();
    }

    private static ResourceFacts activeProject(UUID projectId) {
        return ResourceFacts.project(projectId, AccountStatus.ACTIVE);
    }

    private static ResourceFacts ownIncidentIn(UUID projectId) {
        return ResourceFacts.incident(projectId, AccountStatus.ACTIVE, ACTOR, false, false);
    }

    private static ResourceFacts othersIncidentIn(UUID projectId) {
        return ResourceFacts.incident(projectId, AccountStatus.ACTIVE, SOMEONE_ELSE, false, false);
    }

    private static ResourceFacts sharedIncidentIn(UUID projectId, boolean isPublished) {
        return ResourceFacts.incident(projectId, AccountStatus.ACTIVE, SOMEONE_ELSE, true, isPublished);
    }
}
