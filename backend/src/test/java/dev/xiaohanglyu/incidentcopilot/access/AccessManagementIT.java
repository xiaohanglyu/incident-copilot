package dev.xiaohanglyu.incidentcopilot.access;

import java.lang.reflect.Method;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import ch.qos.logback.classic.Level;
import dev.xiaohanglyu.incidentcopilot.IncidentCopilotApplication;
import dev.xiaohanglyu.incidentcopilot.access.service.UserAdministration;
import dev.xiaohanglyu.incidentcopilot.support.FakeOidcProvider;
import dev.xiaohanglyu.incidentcopilot.support.FakeOidcProvider.Identity;
import dev.xiaohanglyu.incidentcopilot.support.LogCapture;
import dev.xiaohanglyu.incidentcopilot.support.SharedSessionContainers;
import dev.xiaohanglyu.incidentcopilot.support.TestBrowser;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static dev.xiaohanglyu.incidentcopilot.support.TestBrowser.location;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The access management API end to end: real sessions from a fake OIDC provider, real
 * PostgreSQL and Redis. Admins are arranged directly in the database, because bootstrap
 * has its own test and runs at most once per database.
 *
 * <p>The database is shared with other tests, so every user and project here gets a
 * unique name and assertions filter on it.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ImportTestcontainers(SharedSessionContainers.class)
class AccessManagementIT {

    private static final String REGISTRATION_ID = "enterprise";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final FakeOidcProvider provider = FakeOidcProvider.start(REGISTRATION_ID);

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @Autowired
    private UserAdministration userAdministration;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @DynamicPropertySource
    static void providerProperties(DynamicPropertyRegistry registry) {
        provider.properties().forEach((name, value) -> registry.add(name, () -> value));
    }

    @AfterEach
    void resetProvider() {
        provider.reset();
    }

    @AfterAll
    static void stopProvider() {
        provider.close();
    }

    // Discovery and roleless users

    @Test
    void letsAUserWithoutRolesReadTheirProfileAndEmptyDiscoveryPages() {
        Actor user = signIn("Roleless");

        assertThat(user.get("/api/v1/me").statusCode()).isEqualTo(200);
        for (String path : List.of("/api/v1/me/roles", "/api/v1/me/permissions", "/api/v1/projects")) {
            HttpResponse<String> response = user.get(path);
            assertThat(response.statusCode()).as(path).isEqualTo(200);
            assertNoStoreWithRequestId(response);
            assertThat(json(response).get("content").size()).isZero();
            assertThat(json(response).get("totalElements").asLong()).isZero();
            assertThat(json(response).get("totalPages").asInt()).isZero();
            assertThat(json(response).get("page").asInt()).isZero();
            assertThat(json(response).get("size").asInt()).isEqualTo(10);
        }
    }

    @Test
    void refusesAdminRoutesToAUserWithoutRolesWithoutRevealingTargets() {
        Actor user = signIn("Roleless");

        assertError(user.get("/api/v1/users"), 403, "FORBIDDEN");
        assertError(user.get("/api/v1/roles"), 403, "FORBIDDEN");
        assertError(user.get("/api/v1/users/" + UUID.randomUUID()), 403, "FORBIDDEN");
        assertError(user.get("/api/v1/projects/" + UUID.randomUUID()), 403, "FORBIDDEN");
        assertError(user.send("POST", "/api/v1/projects", "{\"name\":\"x\",\"ownerIds\":[\"" + UUID.randomUUID() + "\"]}"),
                403, "FORBIDDEN");
        assertError(user.send("PATCH", "/api/v1/projects/" + UUID.randomUUID() + "/status", "{\"status\":\"ACTIVE\"}"),
                403, "FORBIDDEN");
    }

    @Test
    void answersEveryAccessRouteWith401WithoutASession() {
        TestBrowser anonymous = new TestBrowser(port, REGISTRATION_ID);

        for (String path : List.of("/api/v1/me/roles", "/api/v1/me/permissions", "/api/v1/users", "/api/v1/roles",
                "/api/v1/projects")) {
            assertError(anonymous.get(path), 401, "UNAUTHENTICATED");
        }
    }

    @Test
    void deniesRoutesNobodyConfigured() {
        Actor admin = admin("Admin");

        assertError(admin.get("/actuator/env"), 403, "FORBIDDEN");
        assertError(new TestBrowser(port, REGISTRATION_ID).get("/internal"), 401, "UNAUTHENTICATED");
    }

    @Test
    void declaresAnAccessRuleOnEveryApiHandler() {
        List<String> handlersWithoutRule = new ArrayList<>();
        handlerMapping.getHandlerMethods().forEach((mapping, handler) -> {
            boolean isApi = mapping.getPatternValues().stream().anyMatch(pattern -> pattern.startsWith("/api/"));
            Method method = handler.getMethod();
            boolean hasRule = method.isAnnotationPresent(PreAuthorize.class)
                    || method.getDeclaringClass().isAnnotationPresent(PreAuthorize.class);
            if (isApi && !hasRule) {
                handlersWithoutRule.add(method.toString());
            }
        });

        assertThat(handlersWithoutRule).isEmpty();
    }

    @Test
    void showsAnAdminTheirGlobalGrantsWithANullProject() {
        Actor admin = admin("Admin");

        JsonNode roles = json(admin.get("/api/v1/me/roles")).get("content");
        JsonNode permissions = json(admin.get("/api/v1/me/permissions?size=100")).get("content");

        assertThat(roles.size()).isEqualTo(1);
        assertThat(roles.get(0).get("role").asString()).isEqualTo("ADMIN");
        assertThat(roles.get(0).get("projectId").isNull()).isTrue();
        assertThat(triples(permissions)).contains("APPROVE_ACTION:OWN:null", "MANAGE_USERS_AND_ROLES:ALL:null",
                "VIEW_TOOL_REGISTRY:ALL:null", "VIEW_PROJECT_TOOLS:ALL:null")
                .hasSize(26);
    }

    @Test
    void keepsDiscoveryWithinProjectBoundaries() {
        Actor admin = admin("Admin");
        Actor user = signIn("Owner and stakeholder");
        Actor otherOwner = signIn("Other owner");
        UUID commerce = createProject(admin, "Commerce", user.id());
        UUID billing = createProject(admin, "Billing", otherOwner.id());
        assertThat(otherOwner.send("PUT", membersPath(billing, user.id()) + "/roles", "{\"roles\":[\"STAKEHOLDER\"]}")
                .statusCode()).isEqualTo(204);

        JsonNode roles = json(user.get("/api/v1/me/roles")).get("content");
        List<String> permissions = triples(json(user.get("/api/v1/me/permissions?size=100")).get("content"));

        List<String> expectedRoles = new ArrayList<>(List.of("PROJECT_OWNER:" + commerce, "STAKEHOLDER:" + billing));
        expectedRoles.sort((first, second) -> first.substring(first.indexOf(':')).compareTo(second.substring(second.indexOf(':'))));
        assertThat(pairs(roles)).containsExactlyElementsOf(expectedRoles);
        assertThat(permissions).contains("MANAGE_PROJECT_MEMBERS:PROJECT:" + commerce, "VIEW_INCIDENT:SHARED:" + billing,
                "REVIEW_POSTMORTEM:PUBLISHED:" + billing)
                .doesNotContain("MANAGE_PROJECT_MEMBERS:PROJECT:" + billing, "VIEW_RAW_EVIDENCE:PROJECT:" + billing);
        assertError(user.get("/api/v1/projects/" + billing + "/members"), 403, "FORBIDDEN");
        assertThat(user.get("/api/v1/projects/" + billing).statusCode()).isEqualTo(200);
    }

    @Test
    void listsTheRoleCatalogSortedByCode() {
        JsonNode roles = json(admin("Admin").get("/api/v1/roles")).get("content");

        assertThat(roles.findValuesAsString("code"))
                .containsExactly("ADMIN", "ON_CALL_ENGINEER", "PROJECT_OWNER", "STAKEHOLDER");
        assertThat(roles.findValuesAsString("scope")).containsExactly("GLOBAL", "PROJECT", "PROJECT", "PROJECT");
    }

    // User search

    @Test
    void findsUsersByExactIdNameAndEmailIgnoringCaseForNameAndEmail() {
        Actor admin = admin("Admin");
        Actor target = signIn("Searchable Person");

        assertThat(ids(admin.get("/api/v1/users?id=" + target.id()))).containsExactly(target.id());
        assertThat(ids(admin.get("/api/v1/users?displayName=" + encode(target.name().toUpperCase()))))
                .containsExactly(target.id());
        assertThat(ids(admin.get("/api/v1/users?email=" + encode(target.email().toUpperCase()))))
                .containsExactly(target.id());
        assertThat(ids(admin.get("/api/v1/users?displayName=" + encode(target.name().substring(0, 10))))).isEmpty();
        assertThat(ids(admin.get("/api/v1/users?email=" + encode(target.email()) + "&status=ACTIVE")))
                .containsExactly(target.id());
        assertThat(ids(admin.get("/api/v1/users?email=" + encode(target.email()) + "&status=DISABLED"))).isEmpty();
        assertThat(ids(admin.get("/api/v1/users?id=" + target.id() + "&role=ADMIN"))).isEmpty();
    }

    @Test
    void listsAUserOnceWhenTheyHoldTheSearchedRoleInSeveralPlaces() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner of two");
        createProject(admin, "First", owner.id());
        createProject(admin, "Second", owner.id());

        HttpResponse<String> response = admin.get("/api/v1/users?role=PROJECT_OWNER&email=" + encode(owner.email()));

        assertThat(ids(response)).containsExactly(owner.id());
        assertThat(json(response).get("totalElements").asLong()).isEqualTo(1);
        JsonNode user = json(response).get("content").get(0);
        assertThat(user.get("globalRoles").size()).isZero();
        assertThat(user.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(user.has("lastLoginAt")).isTrue();
        assertThat(user.has("createdAt")).isTrue();
    }

    @Test
    void pagesUsersWithSizesOneTenAndOneHundredAndRejectsZeroAndOneHundredOne() {
        Actor admin = admin("Admin");
        signIn("Paged");
        signIn("Paged");

        for (int size : List.of(1, 10, 100)) {
            HttpResponse<String> page = admin.get("/api/v1/users?size=" + size);
            assertThat(page.statusCode()).isEqualTo(200);
            long total = json(page).get("totalElements").asLong();
            assertThat(json(page).get("size").asInt()).isEqualTo(size);
            assertThat(json(page).get("content").size()).isEqualTo((int) Math.min(size, total));
            assertThat(json(page).get("totalPages").asLong()).isEqualTo((total + size - 1) / size);
        }
        assertError(admin.get("/api/v1/users?size=0"), 400, "INVALID_REQUEST");
        assertError(admin.get("/api/v1/users?size=101"), 400, "INVALID_REQUEST");
        assertError(admin.get("/api/v1/users?page=-1"), 400, "INVALID_REQUEST");
    }

    @Test
    void checksTheMemberListQueryAfterAuthorizationButBeforeTheProjectLookup() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        Actor outsider = signIn("Outsider");
        UUID project = createProject(admin, "Paged members", owner.id());

        assertError(admin.get("/api/v1/projects/" + UUID.randomUUID() + "/members?size=0"), 400, "INVALID_REQUEST");
        assertError(outsider.get("/api/v1/projects/" + project + "/members?size=0"), 403, "FORBIDDEN");
        assertError(owner.get("/api/v1/projects/" + project + "/members?size=0"), 400, "INVALID_REQUEST");
    }

    @Test
    void returnsAnEmptyPageWithFilteredTotalsPastTheEnd() {
        Actor admin = admin("Admin");
        Actor target = signIn("Alone");

        JsonNode page = json(admin.get("/api/v1/users?page=50&email=" + encode(target.email())));

        assertThat(page.get("content").size()).isZero();
        assertThat(page.get("page").asInt()).isEqualTo(50);
        assertThat(page.get("totalElements").asLong()).isEqualTo(1);
        assertThat(page.get("totalPages").asInt()).isEqualTo(1);
    }

    @Test
    void sortsUsersAndBreaksTiesById() {
        Actor admin = admin("Admin");
        Actor first = signIn("Sorted");
        Actor second = signIn("Sorted");
        String sameName = "Same " + UUID.randomUUID();
        jdbcClient.sql("UPDATE app_user SET display_name = :name WHERE id IN (:first, :second)")
                .param("name", sameName).param("first", first.id()).param("second", second.id()).update();

        List<UUID> ascending = ids(admin.get("/api/v1/users?displayName=" + encode(sameName) + "&sort=displayName,asc"));
        List<UUID> newestFirst = ids(admin.get("/api/v1/users?displayName=" + encode(sameName)));

        assertThat(ascending).containsExactlyElementsOf(ascending.stream().sorted(
                (a, b) -> a.toString().compareTo(b.toString())).toList());
        assertThat(newestFirst).containsExactly(second.id(), first.id());
    }

    @Test
    void rejectsInvalidFiltersAndSorts() {
        Actor admin = admin("Admin");

        assertError(admin.get("/api/v1/users?id=nope"), 400, "INVALID_REQUEST");
        assertError(admin.get("/api/v1/users?role=OWNER"), 400, "INVALID_ROLE");
        assertError(admin.get("/api/v1/users?status=LOCKED"), 400, "INVALID_REQUEST");
        assertError(admin.get("/api/v1/users?sort=email"), 400, "INVALID_REQUEST");
        assertError(admin.get("/api/v1/users?name=x"), 400, "INVALID_REQUEST");
        assertError(admin.get("/api/v1/users/not-a-uuid"), 400, "INVALID_REQUEST");
    }

    @Test
    void showsAUserInDetailAndAnswers404ForAnUnknownOne() {
        Actor admin = admin("Admin");
        Actor target = signIn("Detailed");

        JsonNode detail = json(admin.get("/api/v1/users/" + target.id()));

        assertThat(detail.get("displayName").asString()).isEqualTo(target.name());
        assertThat(detail.get("email").asString()).isEqualTo(target.email());
        assertThat(detail.get("updatedAt").isString()).isTrue();
        assertThat(detail.get("disabledAt").isNull()).isTrue();
        assertThat(detail.get("disabledBy").isNull()).isTrue();
        assertThat(detail.has("issuer")).isFalse();
        assertThat(detail.has("subject")).isFalse();
        assertError(admin.get("/api/v1/users/" + UUID.randomUUID()), 404, "USER_NOT_FOUND");
    }

    // Projects and membership

    @Test
    void createsAProjectWithItsOwnersAndALocation() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        String name = unique("Commerce");

        HttpResponse<String> created = admin.send("POST", "/api/v1/projects",
                "{\"name\":\"" + name + "\",\"description\":\"Checkout\",\"ownerIds\":[\"" + owner.id() + "\"]}");

        assertThat(created.statusCode()).isEqualTo(201);
        JsonNode project = json(created);
        assertThat(location(created)).endsWith("/api/v1/projects/" + project.get("id").asString());
        assertThat(project.get("name").asString()).isEqualTo(name);
        assertThat(project.get("description").asString()).isEqualTo("Checkout");
        assertThat(project.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(project.get("createdBy").asString()).isEqualTo(admin.id().toString());
        assertThat(ids(owner.get("/api/v1/projects"), "id")).containsExactly(UUID.fromString(project.get("id").asString()));
    }

    @Test
    void leavesNoProjectWhenTheOwnersAreNotValid() {
        Actor admin = admin("Admin");
        Actor disabled = signIn("Disabled");
        disable(admin, disabled);
        String name = unique("Rejected");

        assertError(createProjectRequest(admin, name, List.of()), 400, "INVALID_REQUEST");
        assertError(createProjectRequest(admin, name, List.of(UUID.randomUUID())), 404, "USER_NOT_FOUND");
        assertError(createProjectRequest(admin, name, List.of(disabled.id())), 409, "USER_DISABLED");
        assertError(createProjectRequest(admin, name, List.of(admin.id())), 409, "SELF_MODIFICATION_NOT_ALLOWED");
        assertError(admin.send("POST", "/api/v1/projects", "{\"name\":"), 400, "INVALID_REQUEST");
        assertThat(jdbcClient.sql("SELECT count(*) FROM project WHERE name = :name").param("name", name)
                .query(Long.class).single()).isZero();
    }

    @Test
    void refusesADuplicateProjectName() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        String name = unique("Duplicate");
        createProjectRequest(admin, name, List.of(owner.id()));

        assertError(createProjectRequest(admin, name, List.of(owner.id())), 409, "PROJECT_NAME_ALREADY_EXISTS");
    }

    @Test
    void letsOwnersManagePeersInTheirProjectOnly() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner one");
        Actor peer = signIn("Owner two");
        Actor member = signIn("Member");
        Actor outsider = signIn("Other project owner");
        UUID project = createProject(admin, "Shared", owner.id(), peer.id());
        UUID otherProject = createProject(admin, "Other", outsider.id());

        assertThat(owner.send("PUT", membersPath(project, member.id()) + "/roles", "{\"roles\":[\"ON_CALL_ENGINEER\"]}")
                .statusCode()).isEqualTo(204);
        assertThat(owner.send("PUT", membersPath(project, member.id()) + "/roles", "{\"roles\":[\"ON_CALL_ENGINEER\"]}")
                .statusCode()).isEqualTo(204);
        assertThat(owner.send("PUT", membersPath(project, member.id()) + "/roles",
                "{\"roles\":[\"PROJECT_OWNER\",\"ON_CALL_ENGINEER\"]}").statusCode()).isEqualTo(204);
        assertThat(member.send("DELETE", membersPath(project, peer.id()), null).statusCode()).isEqualTo(204);
        HttpResponse<String> members = owner.get("/api/v1/projects/" + project + "/members");
        HttpResponse<String> renamed = owner.send("PATCH", "/api/v1/projects/" + project,
                "{\"description\":\"Owned by peers\"}");

        assertThat(members.statusCode()).isEqualTo(200);
        assertNoStoreWithRequestId(members);
        List<UUID> memberIds = ids(members, "userId");
        assertThat(memberIds).containsExactlyInAnyOrder(owner.id(), member.id())
                .isSortedAccordingTo((a, b) -> a.toString().compareTo(b.toString()));
        JsonNode memberEntry = findMember(json(members), member.id());
        assertThat(memberEntry.get("roles").valueStream().map(JsonNode::asString))
                .containsExactly("ON_CALL_ENGINEER", "PROJECT_OWNER");
        assertThat(memberEntry.get("displayName").asString()).isEqualTo(member.name());
        assertThat(renamed.statusCode()).isEqualTo(200);
        assertThat(json(renamed).get("description").asString()).isEqualTo("Owned by peers");
        assertThat(jdbcClient.sql("SELECT count(*) FROM project_user_role WHERE project_id = :p AND user_id = :u")
                .param("p", project).param("u", member.id()).query(Long.class).single()).isEqualTo(2);
        assertError(owner.get("/api/v1/projects/" + otherProject + "/members"), 403, "FORBIDDEN");
        assertError(owner.send("PUT", membersPath(otherProject, member.id()) + "/roles", "{\"roles\":[\"STAKEHOLDER\"]}"),
                403, "FORBIDDEN");
        assertError(owner.send("PATCH", "/api/v1/projects/" + otherProject, "{\"name\":\"Taken over\"}"), 403,
                "FORBIDDEN");
        assertError(owner.get("/api/v1/users"), 403, "FORBIDDEN");
        assertError(owner.send("PUT", "/api/v1/users/" + member.id() + "/roles", "{\"roles\":[\"ADMIN\"]}"), 403,
                "FORBIDDEN");
    }

    @Test
    void refusesMismatchedProjectAndMemberIds() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        Actor elsewhere = signIn("Elsewhere");
        UUID project = createProject(admin, "Here", owner.id());
        createProject(admin, "There", elsewhere.id());

        assertError(owner.send("DELETE", membersPath(project, elsewhere.id()), null), 404, "USER_NOT_FOUND");
        assertError(admin.get("/api/v1/projects/" + UUID.randomUUID()), 404, "PROJECT_NOT_FOUND");
        assertError(admin.send("PUT", membersPath(UUID.randomUUID(), owner.id()) + "/roles",
                "{\"roles\":[\"STAKEHOLDER\"]}"), 404, "PROJECT_NOT_FOUND");
    }

    @Test
    void namesTheProblemWithAnInvalidRoleOrStatus() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        UUID project = createProject(admin, "Validated", owner.id());

        assertError(admin.send("PUT", "/api/v1/users/" + owner.id() + "/roles", "{\"roles\":[\"SUPERUSER\"]}"), 400,
                "INVALID_ROLE");
        assertError(admin.send("PUT", "/api/v1/users/" + owner.id() + "/roles", "{\"roles\":[\"PROJECT_OWNER\"]}"), 400,
                "INVALID_ROLE_SCOPE");
        assertError(admin.send("PUT", membersPath(project, owner.id()) + "/roles", "{\"roles\":[\"ADMIN\"]}"), 400,
                "INVALID_ROLE_SCOPE");
        assertError(admin.send("PUT", membersPath(project, owner.id()) + "/roles", "{\"roles\":[]}"), 400,
                "INVALID_REQUEST");
        assertError(admin.send("PATCH", "/api/v1/users/" + owner.id() + "/status", "{\"status\":\"LOCKED\"}"), 400,
                "INVALID_REQUEST");
        assertError(admin.send("PATCH", "/api/v1/projects/" + project, "{}"), 400, "INVALID_REQUEST");
        assertError(admin.send("PUT", "/api/v1/users/" + owner.id() + "/roles", "not json"), 400, "INVALID_REQUEST");
    }

    @Test
    void requiresTheCsrfTokenOnEveryWrite() {
        Actor admin = admin("Admin");
        Actor target = signIn("Target");

        HttpResponse<String> withoutToken = admin.browser().sendJson("PUT", "/api/v1/users/" + target.id() + "/roles",
                "{\"roles\":[\"ADMIN\"]}");

        assertError(withoutToken, 403, "FORBIDDEN");
        assertThat(json(admin.get("/api/v1/users/" + target.id())).get("globalRoles").size()).isZero();
    }

    // Protection rules

    @Test
    void refusesEveryChangeToOnesOwnRolesOrStatus() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        UUID project = createProject(admin, "Self", owner.id());

        assertError(admin.send("PUT", "/api/v1/users/" + admin.id() + "/roles", "{\"roles\":[\"ADMIN\"]}"), 409,
                "SELF_MODIFICATION_NOT_ALLOWED");
        assertError(admin.send("PATCH", "/api/v1/users/" + admin.id() + "/status", "{\"status\":\"ACTIVE\"}"), 409,
                "SELF_MODIFICATION_NOT_ALLOWED");
        assertError(admin.send("PUT", membersPath(project, admin.id()) + "/roles", "{\"roles\":[\"STAKEHOLDER\"]}"),
                409, "SELF_MODIFICATION_NOT_ALLOWED");
        assertError(owner.send("PUT", membersPath(project, owner.id()) + "/roles", "{\"roles\":[\"PROJECT_OWNER\"]}"),
                409, "SELF_MODIFICATION_NOT_ALLOWED");
        assertError(owner.send("DELETE", membersPath(project, owner.id()), null), 409, "SELF_MODIFICATION_NOT_ALLOWED");
    }

    @Test
    void keepsTheLastActiveOwnerOfAnActiveProject() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Sole owner");
        UUID project = createProject(admin, "Owned", owner.id());

        assertError(admin.send("DELETE", membersPath(project, owner.id()), null), 409, "LAST_ACTIVE_PROJECT_OWNER");
        assertError(admin.send("PUT", membersPath(project, owner.id()) + "/roles", "{\"roles\":[\"STAKEHOLDER\"]}"),
                409, "LAST_ACTIVE_PROJECT_OWNER");
        assertError(admin.send("PATCH", "/api/v1/users/" + owner.id() + "/status", "{\"status\":\"DISABLED\"}"), 409,
                "LAST_ACTIVE_PROJECT_OWNER");
        assertThat(json(admin.get("/api/v1/users/" + owner.id())).get("status").asString()).isEqualTo("ACTIVE");
        assertThat(owner.get("/api/v1/projects/" + project + "/members").statusCode()).isEqualTo(200);
    }

    @Test
    void letsOnlyOneOfTwoAdminsDemotingEachOtherSucceed() throws Exception {
        Actor first = admin("First admin");
        Actor second = admin("Second admin");

        List<Integer> statuses = concurrently(
                () -> first.send("PUT", "/api/v1/users/" + second.id() + "/roles", "{\"roles\":[]}").statusCode(),
                () -> second.send("PUT", "/api/v1/users/" + first.id() + "/roles", "{\"roles\":[]}").statusCode());

        assertThat(statuses).containsExactlyInAnyOrder(204, 403);
        assertThat(isAdmin(first.id()) || isAdmin(second.id())).isTrue();
    }

    @Test
    void letsOnlyOneOfTwoConcurrentOwnerRemovalsSucceed() throws Exception {
        Actor admin = admin("Admin");
        Actor otherAdmin = admin("Other admin");
        Actor firstOwner = signIn("First owner");
        Actor secondOwner = signIn("Second owner");
        UUID project = createProject(admin, "Contested", firstOwner.id(), secondOwner.id());

        List<Integer> statuses = concurrently(
                () -> admin.send("DELETE", membersPath(project, firstOwner.id()), null).statusCode(),
                () -> otherAdmin.send("PATCH", "/api/v1/users/" + secondOwner.id() + "/status",
                        "{\"status\":\"DISABLED\"}").statusCode());

        assertThat(statuses).containsExactlyInAnyOrder(204, 409);
        assertThat(jdbcClient.sql("""
                SELECT count(*) FROM project_user_role r JOIN app_user u ON u.id = r.user_id
                WHERE r.project_id = :p AND r.role_code = 'PROJECT_OWNER' AND u.status = 'ACTIVE'
                """).param("p", project).query(Long.class).single()).isEqualTo(1);
    }

    // Adding members by email or user ID (003-001)

    @Test
    void letsAnAdminAddAMemberByExactEmailIgnoringCaseAndSurroundingSpaces() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        Actor newcomer = signIn("Newcomer");
        UUID project = createProject(admin, "Commerce", owner.id());

        HttpResponse<String> response = admin.send("POST", membersPath(project),
                addByEmail("  " + newcomer.email().toUpperCase() + " ", "ON_CALL_ENGINEER"));

        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        assertNoStoreWithRequestId(response);
        JsonNode member = json(response);
        assertThat(member.get("userId").asString()).isEqualTo(newcomer.id().toString());
        assertThat(member.get("displayName").asString()).isEqualTo(newcomer.name());
        assertThat(member.get("email").asString()).isEqualTo(newcomer.email());
        assertThat(member.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(member.get("roles").valueStream().map(JsonNode::asString).toList())
                .containsExactly("ON_CALL_ENGINEER");
        assertThat(memberRoles(project, newcomer.id())).containsExactly("ON_CALL_ENGINEER");
    }

    @Test
    void letsAnOwnerAddAMemberByUserIdWithSeveralRoles() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        Actor newcomer = signIn("Newcomer");
        UUID project = createProject(admin, "Commerce", owner.id());

        HttpResponse<String> response = owner.send("POST", membersPath(project),
                addByUserId(newcomer.id(), "STAKEHOLDER", "PROJECT_OWNER"));

        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        assertThat(json(response).get("roles").valueStream().map(JsonNode::asString).toList())
                .containsExactly("PROJECT_OWNER", "STAKEHOLDER");
        assertThat(findMember(json(owner.get("/api/v1/projects/" + project + "/members")), newcomer.id())
                .get("roles").size()).isEqualTo(2);
    }

    @Test
    void doesNotMatchPartOfAnEmail() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        Actor newcomer = signIn("Newcomer");
        UUID project = createProject(admin, "Commerce", owner.id());
        String email = newcomer.email();

        for (String partial : List.of(email.substring(1), email.substring(0, email.length() - 1),
                email.substring(0, email.indexOf('@')) + "@example")) {
            assertError(owner.send("POST", membersPath(project), addByEmail(partial, "STAKEHOLDER")), 404,
                    "USER_NOT_FOUND");
        }
        assertThat(memberRoles(project, newcomer.id())).isEmpty();
    }

    @Test
    void keepsAnOwnerFromBrowsingUsersOrLookingThemUpThroughAnotherProject() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        Actor otherOwner = signIn("Other owner");
        Actor existing = signIn("Existing");
        createProject(admin, "Mine", owner.id());
        UUID otherProject = createProject(admin, "Theirs", otherOwner.id());

        assertError(owner.get("/api/v1/users"), 403, "FORBIDDEN");
        assertError(owner.get("/api/v1/users?email=" + encode(existing.email())), 403, "FORBIDDEN");
        HttpResponse<String> known = owner.send("POST", membersPath(otherProject), addByEmail(existing.email(), "STAKEHOLDER"));
        HttpResponse<String> unknown = owner.send("POST", membersPath(otherProject),
                addByEmail("nobody-" + UUID.randomUUID() + "@example.com", "STAKEHOLDER"));
        HttpResponse<String> byId = owner.send("POST", membersPath(otherProject), addByUserId(existing.id(), "STAKEHOLDER"));
        HttpResponse<String> unknownProject = owner.send("POST", membersPath(UUID.randomUUID()),
                addByEmail(existing.email(), "STAKEHOLDER"));

        for (HttpResponse<String> response : List.of(known, unknown, byId, unknownProject)) {
            assertError(response, 403, "FORBIDDEN");
            assertThat(json(response).get("message").asString()).isEqualTo(json(known).get("message").asString());
        }
        assertThat(memberRoles(otherProject, existing.id())).isEmpty();
    }

    @Test
    void refusesToAddMembersWithoutASessionOrCsrfToken() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        Actor newcomer = signIn("Newcomer");
        UUID project = createProject(admin, "Commerce", owner.id());

        assertError(new TestBrowser(port, REGISTRATION_ID).sendJson("POST", membersPath(project),
                addByUserId(newcomer.id(), "STAKEHOLDER")), 401, "UNAUTHENTICATED");
        assertError(owner.browser().sendJson("POST", membersPath(project), addByUserId(newcomer.id(), "STAKEHOLDER")),
                403, "FORBIDDEN");
        assertThat(memberRoles(project, newcomer.id())).isEmpty();
    }

    @Test
    void requiresAUserIdWhenAnActiveAndADisabledAccountShareAnEmail() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        String sharedEmail = "shared-" + UUID.randomUUID() + "@example.com";
        Actor active = signInWithEmail("Active twin", sharedEmail);
        Actor disabled = signInWithEmail("Disabled twin", sharedEmail.toUpperCase());
        disable(admin, disabled);
        UUID project = createProject(admin, "Commerce", owner.id());

        assertError(owner.send("POST", membersPath(project), addByEmail(sharedEmail, "STAKEHOLDER")), 409,
                "AMBIGUOUS_EMAIL");
        HttpResponse<String> response = owner.send("POST", membersPath(project), addByUserId(active.id(), "STAKEHOLDER"));

        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        assertThat(memberRoles(project, active.id())).containsExactly("STAKEHOLDER");
        assertThat(memberRoles(project, disabled.id())).isEmpty();
        assertThat(response.body()).doesNotContain(disabled.id().toString());
    }

    @Test
    void doesNotRevealCandidatesForAnAmbiguousEmail() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        String sharedEmail = "twin-" + UUID.randomUUID() + "@example.com";
        Actor first = signInWithEmail("First twin", sharedEmail);
        Actor second = signInWithEmail("Second twin", sharedEmail);
        UUID project = createProject(admin, "Commerce", owner.id());

        HttpResponse<String> response = owner.send("POST", membersPath(project), addByEmail(sharedEmail, "STAKEHOLDER"));

        assertError(response, 409, "AMBIGUOUS_EMAIL");
        assertThat(response.body()).doesNotContain(first.id().toString(), second.id().toString(), first.name(),
                second.name());
    }

    @Test
    void leavesAssignmentsUnchangedWhenAnAdditionFails() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        Actor member = signIn("Member");
        Actor newcomer = signIn("Newcomer");
        Actor disabled = signIn("Disabled");
        disable(admin, disabled);
        UUID project = createProject(admin, "Commerce", owner.id());
        assertThat(owner.send("PUT", membersPath(project, member.id()) + "/roles", "{\"roles\":[\"STAKEHOLDER\"]}")
                .statusCode()).isEqualTo(204);
        List<String> before = assignments(project);
        String path = membersPath(project);

        assertError(owner.send("POST", path, "{\"email\":\"" + newcomer.email() + "\",\"userId\":\"" + newcomer.id()
                + "\",\"roles\":[\"STAKEHOLDER\"]}"), 400, "INVALID_REQUEST");
        assertError(owner.send("POST", path, "{\"roles\":[\"STAKEHOLDER\"]}"), 400, "INVALID_REQUEST");
        assertError(owner.send("POST", path, addByEmail("   ", "STAKEHOLDER")), 400, "INVALID_REQUEST");
        assertError(owner.send("POST", path, addByEmail("not-an-email", "STAKEHOLDER")), 400, "INVALID_REQUEST");
        assertError(owner.send("POST", path, addByEmail("a".repeat(309) + "@example.com", "STAKEHOLDER")), 400,
                "INVALID_REQUEST");
        assertError(owner.send("POST", path, "{\"userId\":\"not-a-uuid\",\"roles\":[\"STAKEHOLDER\"]}"), 400,
                "INVALID_REQUEST");
        assertError(owner.send("POST", path, addByUserId(newcomer.id())), 400, "INVALID_REQUEST");
        assertError(owner.send("POST", path, addByUserId(newcomer.id(), "STAKEHOLDER", "STAKEHOLDER")), 400,
                "INVALID_REQUEST");
        assertError(owner.send("POST", path, addByUserId(newcomer.id(), "SUPERUSER")), 400, "INVALID_ROLE");
        assertError(owner.send("POST", path, addByUserId(newcomer.id(), "ADMIN")), 400, "INVALID_ROLE_SCOPE");
        assertError(owner.send("POST", path, addByUserId(UUID.randomUUID(), "STAKEHOLDER")), 404, "USER_NOT_FOUND");
        assertError(owner.send("POST", path, addByEmail("missing-" + UUID.randomUUID() + "@example.com", "STAKEHOLDER")),
                404, "USER_NOT_FOUND");
        assertError(owner.send("POST", path, addByUserId(disabled.id(), "STAKEHOLDER")), 409, "USER_DISABLED");
        assertError(owner.send("POST", path, addByEmail(disabled.email(), "STAKEHOLDER")), 409, "USER_DISABLED");
        assertError(owner.send("POST", path, addByUserId(owner.id(), "STAKEHOLDER")), 409,
                "SELF_MODIFICATION_NOT_ALLOWED");
        assertError(owner.send("POST", path, addByUserId(member.id(), "PROJECT_OWNER")), 409, "ALREADY_PROJECT_MEMBER");
        assertError(owner.send("POST", path, addByEmail(member.email(), "ON_CALL_ENGINEER")), 409,
                "ALREADY_PROJECT_MEMBER");

        assertThat(assignments(project)).isEqualTo(before);
        assertThat(memberRoles(project, member.id())).containsExactly("STAKEHOLDER");
    }

    @Test
    void letsOnlyAnAdminAddMembersToADisabledProject() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        Actor newcomer = signIn("Newcomer");
        UUID project = createProject(admin, "Commerce", owner.id());
        assertThat(admin.send("PATCH", "/api/v1/projects/" + project + "/status", "{\"status\":\"DISABLED\"}")
                .statusCode()).isEqualTo(204);

        assertError(owner.send("POST", membersPath(project), addByUserId(newcomer.id(), "STAKEHOLDER")), 403,
                "FORBIDDEN");
        assertThat(memberRoles(project, newcomer.id())).isEmpty();
        assertThat(admin.send("POST", membersPath(project), addByUserId(newcomer.id(), "STAKEHOLDER")).statusCode())
                .isEqualTo(201);
    }

    @Test
    void keepsTheFirstRoleSetWhenTheSameUserIsAddedTwiceAtOnce() throws Exception {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        Actor newcomer = signIn("Newcomer");
        UUID project = createProject(admin, "Commerce", owner.id());

        List<Integer> statuses = concurrently(
                () -> admin.send("POST", membersPath(project), addByEmail(newcomer.email(), "STAKEHOLDER")).statusCode(),
                () -> owner.send("POST", membersPath(project), addByUserId(newcomer.id(), "ON_CALL_ENGINEER", "PROJECT_OWNER"))
                        .statusCode());

        assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        List<String> roles = memberRoles(project, newcomer.id());
        assertThat(roles).isIn(List.of("STAKEHOLDER"), List.of("ON_CALL_ENGINEER", "PROJECT_OWNER"));
        String expected = statuses.getFirst() == 201 ? "[STAKEHOLDER]" : "[ON_CALL_ENGINEER, PROJECT_OWNER]";
        assertThat(roles.toString()).isEqualTo(expected);
    }

    @Test
    void neverReplacesRolesWhenAnAdditionIsRetried() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        Actor newcomer = signIn("Newcomer");
        UUID project = createProject(admin, "Commerce", owner.id());
        assertThat(owner.send("POST", membersPath(project), addByUserId(newcomer.id(), "ON_CALL_ENGINEER")).statusCode())
                .isEqualTo(201);

        assertError(owner.send("POST", membersPath(project), addByUserId(newcomer.id(), "STAKEHOLDER")), 409,
                "ALREADY_PROJECT_MEMBER");

        assertThat(memberRoles(project, newcomer.id())).containsExactly("ON_CALL_ENGINEER");
    }

    // Sessions, status, and changes across instances

    @Test
    void endsEverySessionOfADisabledUserOnEveryInstanceAndRequiresAFreshSignIn() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        Actor user = signIn("Disabled later");
        UUID project = createProject(admin, "Kept", owner.id());
        owner.send("PUT", membersPath(project, user.id()) + "/roles", "{\"roles\":[\"STAKEHOLDER\"]}");
        TestBrowser secondSession = signInAgain(user);
        TestBrowser thirdSession = signInAgain(user);

        try (ConfigurableApplicationContext otherInstance = startInstance()) {
            TestBrowser onOtherInstance = new TestBrowser(portOf(otherInstance), REGISTRATION_ID);
            onOtherInstance.useSessionId(user.browser().sessionId());
            disable(admin, user);
            JsonNode disabledDetail = json(admin.get("/api/v1/users/" + user.id()));

            assertError(onOtherInstance.get("/api/v1/me/roles"), 403, "USER_DISABLED");
            assertError(onOtherInstance.get("/api/v1/me/roles"), 401, "UNAUTHENTICATED");
            assertError(secondSession.get("/api/v1/me"), 403, "USER_DISABLED");
            assertThat(location(signInAs(user).signInWithoutForm())).endsWith("/sign-in-error");
            assertThat(disabledDetail.get("disabledBy").asString()).isEqualTo(admin.id().toString());
            assertThat(disabledDetail.get("disabledAt").isString()).isTrue();
        }

        assertThat(admin.send("PATCH", "/api/v1/users/" + user.id() + "/status", "{\"status\":\"ACTIVE\"}").statusCode())
                .isEqualTo(204);
        assertError(thirdSession.get("/api/v1/me"), 401, "UNAUTHENTICATED");
        TestBrowser fresh = signInAgain(user);
        assertThat(fresh.get("/api/v1/me").statusCode()).isEqualTo(200);
        assertThat(pairs(json(fresh.get("/api/v1/me/roles")).get("content"))).containsExactly("STAKEHOLDER:" + project);
        JsonNode reactivated = json(admin.get("/api/v1/users/" + user.id()));
        assertThat(reactivated.get("disabledAt").isNull()).isTrue();
        assertThat(reactivated.get("disabledBy").isNull()).isTrue();
    }

    @Test
    void appliesRoleChangesOnTheNextRequestOnEveryInstance() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        Actor user = signIn("Promoted");
        UUID project = createProject(admin, "Live", owner.id());

        try (ConfigurableApplicationContext otherInstance = startInstance()) {
            TestBrowser onOtherInstance = new TestBrowser(portOf(otherInstance), REGISTRATION_ID);
            onOtherInstance.useSessionId(user.browser().sessionId());
            assertError(onOtherInstance.get("/api/v1/projects/" + project + "/members"), 403, "FORBIDDEN");

            admin.send("PUT", membersPath(project, user.id()) + "/roles", "{\"roles\":[\"PROJECT_OWNER\"]}");
            assertThat(onOtherInstance.get("/api/v1/projects/" + project + "/members").statusCode()).isEqualTo(200);

            admin.send("DELETE", membersPath(project, user.id()), null);
            assertError(onOtherInstance.get("/api/v1/projects/" + project + "/members"), 403, "FORBIDDEN");
            assertError(onOtherInstance.get("/api/v1/projects/" + project), 403, "FORBIDDEN");
        }
    }

    @Test
    void leavesADisabledProjectToAdminsAndRequiresAnActiveOwnerToReactivate() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        UUID project = createProject(admin, "Paused", owner.id());

        assertThat(admin.send("PATCH", "/api/v1/projects/" + project + "/status", "{\"status\":\"DISABLED\"}")
                .statusCode()).isEqualTo(204);

        assertError(owner.get("/api/v1/projects/" + project), 403, "FORBIDDEN");
        assertThat(ids(owner.get("/api/v1/projects"), "id")).isEmpty();
        assertThat(json(owner.get("/api/v1/me/roles")).get("content").size()).isZero();
        assertThat(json(admin.get("/api/v1/projects/" + project)).get("status").asString()).isEqualTo("DISABLED");
        assertThat(admin.get("/api/v1/projects/" + project + "/members").statusCode()).isEqualTo(200);
        assertThat(ids(admin.get("/api/v1/projects?size=100"), "id")).contains(project);
        // A disabled project keeps its members, so its only owner can now be disabled.
        disable(admin, owner);
        assertError(admin.send("PATCH", "/api/v1/projects/" + project + "/status", "{\"status\":\"ACTIVE\"}"), 409,
                "LAST_ACTIVE_PROJECT_OWNER");
        admin.send("PATCH", "/api/v1/users/" + owner.id() + "/status", "{\"status\":\"ACTIVE\"}");
        assertThat(admin.send("PATCH", "/api/v1/projects/" + project + "/status", "{\"status\":\"ACTIVE\"}")
                .statusCode()).isEqualTo(204);
    }

    // Mixed UUID versions: rows from before V4 keep their UUID v4 keys, new rows get UUID v7

    @Test
    void servesUuidV4AndUuidV7UsersAndProjectsAlike() {
        Actor admin = admin("Admin");
        Actor legacyOwner = signInWithUuidV4("Legacy owner");
        Actor newMember = signIn("New member");
        Actor outsider = signInWithUuidV4("Outsider");
        UUID legacyProject = insertUuidV4Project("Legacy", admin.id(), legacyOwner.id(), Instant.now());
        UUID newProject = createProject(admin, "New", legacyOwner.id());

        assertThat(List.of(legacyOwner.id(), outsider.id(), legacyProject)).allSatisfy(id -> assertThat(id.version()).isEqualTo(4));
        assertThat(List.of(admin.id(), newMember.id(), newProject)).allSatisfy(id -> assertThat(id.version()).isEqualTo(7));
        assertThat(ids(legacyOwner.get("/api/v1/projects"), "id")).containsExactlyInAnyOrder(legacyProject, newProject);
        assertThat(legacyOwner.send("POST", membersPath(legacyProject), addByUserId(newMember.id(), "STAKEHOLDER"))
                .statusCode()).isEqualTo(201);
        assertThat(legacyOwner.send("POST", membersPath(newProject), addByUserId(outsider.id(), "STAKEHOLDER"))
                .statusCode()).isEqualTo(201);
        assertThat(newMember.get("/api/v1/projects/" + legacyProject).statusCode()).isEqualTo(200);
        assertThat(outsider.get("/api/v1/projects/" + newProject).statusCode()).isEqualTo(200);
        assertError(outsider.get(membersPath(legacyProject)), 403, "FORBIDDEN");
        assertError(newMember.get(membersPath(newProject)), 403, "FORBIDDEN");
        assertThat(json(admin.get("/api/v1/users/" + legacyOwner.id())).get("id").asString())
                .isEqualTo(legacyOwner.id().toString());
    }

    @Test
    void pagesAndSortsUsersWithMixedUuidVersionsById() {
        Actor admin = admin("Admin");
        List<UUID> users = List.of(signInWithUuidV4("Mixed").id(), signIn("Mixed").id(), signInWithUuidV4("Mixed").id(),
                signIn("Mixed").id());
        String sameName = "Mixed " + UUID.randomUUID();
        // The same name and creation time, so only the ID orders them.
        jdbcClient.sql("UPDATE app_user SET display_name = :name, created_at = :at WHERE id IN (:ids)")
                .param("name", sameName).param("at", java.sql.Timestamp.from(Instant.now())).param("ids", users).update();
        List<UUID> byId = users.stream().sorted((a, b) -> a.toString().compareTo(b.toString())).toList();
        String filter = "/api/v1/users?displayName=" + encode(sameName);

        assertThat(ids(admin.get(filter + "&size=100"))).containsExactlyElementsOf(byId);
        assertThat(ids(admin.get(filter + "&sort=displayName,asc"))).containsExactlyElementsOf(byId);
        assertThat(pagesOfOne(admin, filter)).containsExactlyElementsOf(byId);
    }

    @Test
    void pagesProjectsWithMixedUuidVersionsNewestFirstThenById() {
        Actor admin = admin("Admin");
        Actor owner = signInWithUuidV4("Mixed owner");
        Instant tied = Instant.now();
        List<UUID> projects = new ArrayList<>(List.of(
                insertUuidV4Project("Mixed", admin.id(), owner.id(), tied),
                createProject(admin, "Mixed", owner.id()),
                insertUuidV4Project("Mixed", admin.id(), owner.id(), tied),
                createProject(admin, "Mixed", owner.id())));
        UUID older = insertUuidV4Project("Older", admin.id(), owner.id(), tied.minusSeconds(60));
        jdbcClient.sql("UPDATE project SET created_at = :at WHERE id IN (:ids)")
                .param("at", java.sql.Timestamp.from(tied)).param("ids", projects).update();
        projects.sort((a, b) -> a.toString().compareTo(b.toString()));
        projects.add(older);

        assertThat(ids(owner.get("/api/v1/projects?size=100"), "id")).containsExactlyElementsOf(projects);
        assertThat(pagesOfOne(owner, "/api/v1/projects?")).containsExactlyElementsOf(projects);
    }

    // Helpers

    // Logging

    @Test
    void logsWhoChangedWhichUserAndProject() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        Actor user = signIn("User");

        try (LogCapture logs = LogCapture.begin()) {
            String userPath = "/api/v1/users/" + user.id();
            UUID project = createProject(admin, "Logged", owner.id());
            String projectPath = "/api/v1/projects/" + project;
            String member = membersPath(project, user.id());
            assertNoContent(admin.send("PUT", userPath + "/roles", "{\"roles\":[\"ADMIN\"]}"));
            assertNoContent(admin.send("PATCH", userPath + "/status", "{\"status\":\"DISABLED\"}"));
            assertNoContent(admin.send("PATCH", userPath + "/status", "{\"status\":\"ACTIVE\"}"));
            assertThat(owner.send("POST", membersPath(project), addByUserId(user.id(), "STAKEHOLDER")).statusCode())
                    .isEqualTo(201);
            assertNoContent(owner.send("PUT", member + "/roles", "{\"roles\":[\"ON_CALL_ENGINEER\"]}"));
            assertNoContent(owner.send("DELETE", member, null));
            assertNoContent(admin.send("PATCH", projectPath + "/status", "{\"status\":\"DISABLED\"}"));

            String byAdmin = "actorId=" + admin.id();
            String byOwner = "actorId=" + owner.id() + " projectId=" + project + " userId=" + user.id();
            assertThat(logs.messages(Level.INFO, "actorId=")).containsExactly(
                    "Project created: " + byAdmin + " projectId=" + project + " ownerIds=[" + owner.id() + "]",
                    "User global roles replaced: " + byAdmin + " userId=" + user.id() + " newRoles=[ADMIN]",
                    "User status changed: " + byAdmin + " userId=" + user.id()
                            + " previousStatus=ACTIVE newStatus=DISABLED",
                    "User status changed: " + byAdmin + " userId=" + user.id()
                            + " previousStatus=DISABLED newStatus=ACTIVE",
                    "Project member added: " + byOwner + " newRoles=[STAKEHOLDER]",
                    "Project member roles replaced: " + byOwner
                            + " previousRoles=[STAKEHOLDER] newRoles=[ON_CALL_ENGINEER]",
                    "Project member removed: " + byOwner + " previousRoles=[ON_CALL_ENGINEER]",
                    "Project status changed: " + byAdmin + " projectId=" + project
                            + " previousStatus=ACTIVE newStatus=DISABLED");
        }
    }

    @Test
    void logsTheStartAndFinishOfAnOperation() {
        Actor admin = admin("Admin");
        Actor user = signIn("User");

        try (LogCapture logs = LogCapture.begin()) {
            disable(admin, user);

            String ids = "actorId=" + admin.id() + " userId=" + user.id();
            assertThat(logs.messages(Level.DEBUG, "User status change")).containsExactly(
                    "User status change started: " + ids,
                    "User status change finished: " + ids + " outcome=COMMITTED");
        }
    }

    @Test
    void logsNoChangeWhenTheStatusStaysTheSame() {
        Actor admin = admin("Admin");
        Actor user = signIn("User");

        try (LogCapture logs = LogCapture.begin()) {
            assertNoContent(admin.send("PATCH", "/api/v1/users/" + user.id() + "/status",
                    "{\"status\":\"ACTIVE\"}"));

            assertThat(logs.messages(Level.DEBUG, "User status change finished")).hasSize(1);
            assertThat(logs.messages(Level.INFO, "actorId=")).isEmpty();
        }
    }

    @Test
    void logsNoCommittedChangeForARejectedOrRolledBackOperation() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Sole owner");
        Actor user = signIn("User");
        UUID project = createProject(admin, "Rejected", owner.id());

        try (LogCapture logs = LogCapture.begin()) {
            assertError(admin.send("PATCH", "/api/v1/users/" + owner.id() + "/status", "{\"status\":\"DISABLED\"}"),
                    409, "LAST_ACTIVE_PROJECT_OWNER");
            assertError(admin.send("DELETE", membersPath(project, owner.id()), null), 409,
                    "LAST_ACTIVE_PROJECT_OWNER");
            transactionTemplate.executeWithoutResult(transaction -> {
                userAdministration.changeStatus(admin.id(), user.id(), "DISABLED");
                transaction.setRollbackOnly();
            });

            assertThat(json(admin.get("/api/v1/users/" + user.id())).get("status").asString()).isEqualTo("ACTIVE");
            assertThat(logs.messages(Level.INFO, "actorId=")).isEmpty();
            assertThat(logs.messages(Level.DEBUG, " finished: ")).hasSize(3)
                    .allSatisfy(message -> assertThat(message).endsWith("outcome=ROLLED_BACK"));
        }
    }

    @Test
    void keepsNamesEmailsAndProjectTextOutOfTheLog() {
        Actor admin = admin("Admin");
        Actor owner = signIn("Owner");
        Actor user = signIn("User");
        String name = unique("name-marker");
        String description = unique("description-marker");
        String unknownEmail = "email-marker-" + UUID.randomUUID() + "@example.com";
        String body = "{\"name\":\"" + name + "\",\"description\":\"" + description + "\",\"ownerIds\":[\""
                + owner.id() + "\"]}";

        try (LogCapture logs = LogCapture.begin()) {
            HttpResponse<String> created = admin.send("POST", "/api/v1/projects", body);
            assertThat(created.statusCode()).isEqualTo(201);
            UUID project = UUID.fromString(json(created).get("id").asString());
            assertThat(owner.send("PATCH", "/api/v1/projects/" + project,
                    "{\"description\":\"" + description + "\"}").statusCode()).isEqualTo(200);
            assertThat(owner.send("POST", membersPath(project), addByEmail(user.email(), "STAKEHOLDER")).statusCode())
                    .isEqualTo(201);

            assertError(admin.send("POST", "/api/v1/projects", body), 409, "PROJECT_NAME_ALREADY_EXISTS");
            assertError(owner.send("POST", membersPath(project), addByEmail(unknownEmail, "STAKEHOLDER")), 404,
                    "USER_NOT_FOUND");

            assertThat(logs.messages(Level.DEBUG, "outcome=COMMITTED")).hasSize(3);
            assertThat(logs.messages(Level.DEBUG, "outcome=ROLLED_BACK")).hasSize(2);
            assertThat(logs.text()).doesNotContain(name, description, unknownEmail, admin.name(), admin.email(),
                    owner.name(), owner.email(), user.name(), user.email());
        }
    }

    /** A signed-in user with their CSRF token. */
    private record Actor(UUID id, String name, String email, TestBrowser browser, String csrfHeader, String csrfToken) {

        HttpResponse<String> get(String path) {
            return browser.get(path);
        }

        HttpResponse<String> send(String method, String path, String jsonBody) {
            return browser.sendJson(method, path, jsonBody, csrfHeader, csrfToken);
        }
    }

    private Actor signIn(String namePrefix) {
        String suffix = UUID.randomUUID().toString();
        Identity identity = new Identity("subject-" + suffix, namePrefix + " " + suffix, "user-" + suffix + "@example.com");
        TestBrowser browser = signInAs(identity);
        assertThat(location(browser.signInWithoutForm())).doesNotContain("sign-in-error");
        JsonNode profile = json(browser.get("/api/v1/me"));
        JsonNode csrf = json(browser.get("/api/v1/csrf"));
        return new Actor(UUID.fromString(profile.get("id").asString()), identity.displayName(), identity.email(), browser,
                csrf.get("headerName").asString(), csrf.get("token").asString());
    }

    /** A user whose row predates V4, so its key is a UUID v4, signed in through the provider. */
    private Actor signInWithUuidV4(String namePrefix) {
        String suffix = UUID.randomUUID().toString();
        Identity identity = new Identity("subject-" + suffix, namePrefix + " " + suffix, "user-" + suffix + "@example.com");
        UUID id = jdbcClient.sql("""
                INSERT INTO app_user (id, issuer, subject, display_name, email, created_at, updated_at, last_login_at)
                VALUES (gen_random_uuid(), :issuer, :subject, :name, :email, now(), now(), now())
                RETURNING id
                """).param("issuer", provider.issuer()).param("subject", identity.subject())
                .param("name", identity.displayName()).param("email", identity.email()).query(UUID.class).single();
        TestBrowser browser = signInAs(identity);
        assertThat(location(browser.signInWithoutForm())).doesNotContain("sign-in-error");
        JsonNode profile = json(browser.get("/api/v1/me"));
        JsonNode csrf = json(browser.get("/api/v1/csrf"));
        assertThat(profile.get("id").asString()).as("signing in keeps the existing key").isEqualTo(id.toString());
        return new Actor(id, identity.displayName(), identity.email(), browser, csrf.get("headerName").asString(),
                csrf.get("token").asString());
    }

    /** A project whose row predates V4, with a UUID v4 key and one owner. */
    private UUID insertUuidV4Project(String namePrefix, UUID createdBy, UUID ownerId, Instant createdAt) {
        UUID projectId = jdbcClient.sql("""
                INSERT INTO project (id, name, status, created_by, created_at, updated_at)
                VALUES (gen_random_uuid(), :name, 'ACTIVE', :createdBy, :at, :at)
                RETURNING id
                """).param("name", unique(namePrefix)).param("createdBy", createdBy)
                .param("at", java.sql.Timestamp.from(createdAt)).query(UUID.class).single();
        jdbcClient.sql("INSERT INTO project_user_role (project_id, user_id, role_code) VALUES (:p, :u, 'PROJECT_OWNER')")
                .param("p", projectId).param("u", ownerId).update();
        return projectId;
    }

    /** Every ID of a list, read one page of size 1 at a time. */
    private static List<UUID> pagesOfOne(Actor actor, String path) {
        String separator = path.endsWith("?") ? "" : "&";
        List<UUID> collected = new ArrayList<>();
        int page = 0;
        long total;
        do {
            JsonNode body = json(actor.get(path + separator + "size=1&page=" + page));
            total = body.get("totalElements").asLong();
            body.get("content").forEach(item -> collected.add(UUID.fromString(item.get("id").asString())));
            page++;
        } while (page < total);
        return collected;
    }

    private TestBrowser signInAs(Identity identity) {
        provider.signInAs(identity);
        return new TestBrowser(port, REGISTRATION_ID);
    }

    private TestBrowser signInAs(Actor actor) {
        return signInAs(new Identity(subjectOf(actor), actor.name(), actor.email()));
    }

    private TestBrowser signInAgain(Actor actor) {
        TestBrowser browser = signInAs(actor);
        assertThat(location(browser.signInWithoutForm())).doesNotContain("sign-in-error");
        return browser;
    }

    private String subjectOf(Actor actor) {
        return jdbcClient.sql("SELECT subject FROM app_user WHERE id = :id").param("id", actor.id()).query(String.class)
                .single();
    }

    private Actor admin(String namePrefix) {
        Actor admin = signIn(namePrefix);
        jdbcClient.sql("INSERT INTO user_role (user_id, role_code) VALUES (:id, 'ADMIN')").param("id", admin.id())
                .update();
        return admin;
    }

    private boolean isAdmin(UUID userId) {
        return jdbcClient.sql("SELECT EXISTS (SELECT 1 FROM user_role WHERE user_id = :id AND role_code = 'ADMIN')")
                .param("id", userId).query(Boolean.class).single();
    }

    private void disable(Actor admin, Actor user) {
        assertThat(admin.send("PATCH", "/api/v1/users/" + user.id() + "/status", "{\"status\":\"DISABLED\"}")
                .statusCode()).isEqualTo(204);
    }

    private UUID createProject(Actor admin, String namePrefix, UUID... ownerIds) {
        HttpResponse<String> response = createProjectRequest(admin, unique(namePrefix), List.of(ownerIds));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return UUID.fromString(json(response).get("id").asString());
    }

    private static HttpResponse<String> createProjectRequest(Actor admin, String name, List<UUID> ownerIds) {
        String owners = String.join(",", ownerIds.stream().map(id -> "\"" + id + "\"").toList());
        return admin.send("POST", "/api/v1/projects", "{\"name\":\"" + name + "\",\"ownerIds\":[" + owners + "]}");
    }

    private Actor signInWithEmail(String namePrefix, String email) {
        String suffix = UUID.randomUUID().toString();
        Identity identity = new Identity("subject-" + suffix, namePrefix + " " + suffix, email);
        TestBrowser browser = signInAs(identity);
        assertThat(location(browser.signInWithoutForm())).doesNotContain("sign-in-error");
        JsonNode profile = json(browser.get("/api/v1/me"));
        JsonNode csrf = json(browser.get("/api/v1/csrf"));
        return new Actor(UUID.fromString(profile.get("id").asString()), identity.displayName(), identity.email(), browser,
                csrf.get("headerName").asString(), csrf.get("token").asString());
    }

    private List<String> memberRoles(UUID projectId, UUID userId) {
        return jdbcClient.sql("""
                SELECT role_code FROM project_user_role WHERE project_id = :p AND user_id = :u ORDER BY role_code
                """).param("p", projectId).param("u", userId).query(String.class).list();
    }

    private List<String> assignments(UUID projectId) {
        return jdbcClient.sql("""
                SELECT user_id || ':' || role_code FROM project_user_role WHERE project_id = :p ORDER BY 1
                """).param("p", projectId).query(String.class).list();
    }

    private static String membersPath(UUID projectId) {
        return "/api/v1/projects/" + projectId + "/members";
    }

    private static String addByEmail(String email, String... roles) {
        return "{\"email\":\"" + email + "\",\"roles\":" + rolesJson(roles) + "}";
    }

    private static String addByUserId(UUID userId, String... roles) {
        return "{\"userId\":\"" + userId + "\",\"roles\":" + rolesJson(roles) + "}";
    }

    private static String rolesJson(String... roles) {
        return "[" + String.join(",", List.of(roles).stream().map(role -> "\"" + role + "\"").toList()) + "]";
    }

    private static String membersPath(UUID projectId, UUID userId) {
        return "/api/v1/projects/" + projectId + "/members/" + userId;
    }

    private ConfigurableApplicationContext startInstance() {
        List<String> arguments = new ArrayList<>(List.of("--server.port=0",
                "--spring.datasource.url=" + SharedSessionContainers.postgres.getJdbcUrl(),
                "--spring.datasource.username=" + SharedSessionContainers.postgres.getUsername(),
                "--spring.datasource.password=" + SharedSessionContainers.postgres.getPassword(),
                "--spring.data.redis.host=" + SharedSessionContainers.redis.getHost(),
                "--spring.data.redis.port=" + SharedSessionContainers.redis.getMappedPort(6379),
                "--spring.data.redis.password="));
        arguments.addAll(provider.arguments());
        return new SpringApplicationBuilder(IncidentCopilotApplication.class).profiles("test")
                .run(arguments.toArray(String[]::new));
    }

    private static int portOf(ConfigurableApplicationContext context) {
        return context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
    }

    @SafeVarargs
    private static List<Integer> concurrently(Supplier<Integer>... calls) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(calls.length)) {
            for (Supplier<Integer> call : calls) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return call.get();
                }));
            }
            start.countDown();
        }
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> future : futures) {
            statuses.add(future.get());
        }
        return statuses;
    }

    private static void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.uri() + " " + response.body()).isEqualTo(status);
        JsonNode error = json(response);
        assertThat(error.get("code").asString()).isEqualTo(code);
        assertThat(error.get("message").asString()).isNotBlank();
        assertThat(response.headers().firstValue("X-Request-ID")).hasValue(error.get("requestId").asString());
    }

    private static void assertNoContent(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.uri() + " " + response.body()).isEqualTo(204);
    }

    private static void assertNoStoreWithRequestId(HttpResponse<String> response) {
        assertThat(response.headers().firstValue("Cache-Control")).hasValueSatisfying(
                value -> assertThat(value).contains("no-store"));
        assertThat(response.headers().firstValue("X-Request-ID")).isPresent();
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                value -> assertThat(value).startsWith("application/json"));
    }

    private static JsonNode findMember(JsonNode page, UUID userId) {
        return page.get("content").valueStream().filter(member -> member.get("userId").asString().equals(userId.toString()))
                .findFirst().orElseThrow();
    }

    private static List<UUID> ids(HttpResponse<String> response) {
        return ids(response, "id");
    }

    private static List<UUID> ids(HttpResponse<String> response, String field) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return json(response).get("content").valueStream().map(node -> UUID.fromString(node.get(field).asString()))
                .toList();
    }

    private static List<String> pairs(JsonNode content) {
        return content.valueStream().map(node -> node.get("role").asString() + ":" + node.get("projectId").asString())
                .toList();
    }

    private static List<String> triples(JsonNode content) {
        return content.valueStream().map(node -> node.get("permission").asString() + ":" + node.get("scope").asString()
                + ":" + (node.get("projectId").isNull() ? "null" : node.get("projectId").asString())).toList();
    }

    private static JsonNode json(HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    private static String unique(String prefix) {
        return prefix + " " + UUID.randomUUID();
    }

    private static String encode(String value) {
        return TestBrowser.encode(value);
    }
}
