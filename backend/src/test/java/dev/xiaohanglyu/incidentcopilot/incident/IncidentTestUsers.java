package dev.xiaohanglyu.incidentcopilot.incident;

import java.net.http.HttpResponse;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.support.FakeOidcProvider;
import dev.xiaohanglyu.incidentcopilot.support.FakeOidcProvider.Identity;
import dev.xiaohanglyu.incidentcopilot.support.TestBrowser;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static dev.xiaohanglyu.incidentcopilot.support.TestBrowser.location;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Signed-in users and projects for the incident tests, each with its own session and CSRF
 * token, created through the API as an admin and an owner would.
 */
public final class IncidentTestUsers {

    public static final String REGISTRATION_ID = "enterprise";
    public static final JsonMapper JSON = JsonMapper.builder().build();

    private final int port;
    private final FakeOidcProvider identityProvider;
    private final JdbcClient jdbcClient;

    public IncidentTestUsers(int port, FakeOidcProvider identityProvider, JdbcClient jdbcClient) {
        this.port = port;
        this.identityProvider = identityProvider;
        this.jdbcClient = jdbcClient;
    }

    /** One signed-in user. */
    public record Actor(UUID id, String name, TestBrowser browser, String csrfHeader, String csrfToken) {

        public HttpResponse<String> get(String path) {
            return browser.get(path);
        }

        public HttpResponse<String> post(String path, String jsonBody) {
            return browser.sendJson("POST", path, jsonBody, csrfHeader, csrfToken);
        }

        /** Posts asking for a server-sent event stream, and returns once the stream ends. */
        public HttpResponse<String> stream(String path, String jsonBody) {
            return browser.sendJson("POST", path, jsonBody, "Accept", "text/event-stream", csrfHeader, csrfToken);
        }

        public HttpResponse<String> patch(String path, String jsonBody) {
            return browser.sendJson("PATCH", path, jsonBody, csrfHeader, csrfToken);
        }

        public HttpResponse<String> put(String path, String jsonBody) {
            return browser.sendJson("PUT", path, jsonBody, csrfHeader, csrfToken);
        }

        public HttpResponse<String> delete(String path) {
            return browser.sendJson("DELETE", path, null, csrfHeader, csrfToken);
        }
    }

    /**
     * A project with two owners, two on-call engineers, a stakeholder, and an admin who is
     * not a member.
     */
    public record Team(UUID project, Actor owner, Actor secondOwner, Actor onCall, Actor teammate, Actor stakeholder,
            Actor admin) {

        public String incidents() {
            return "/api/v1/projects/" + project + "/incidents";
        }
    }

    public Team team() {
        Actor admin = signIn("Admin", true);
        Actor owner = signIn("Owner", false);
        Actor secondOwner = signIn("Second owner", false);
        Actor onCall = signIn("On-call", false);
        Actor teammate = signIn("Teammate", false);
        Actor stakeholder = signIn("Stakeholder", false);

        UUID project = createProject(admin, owner);
        addMember(owner, project, secondOwner, "PROJECT_OWNER");
        addMember(owner, project, onCall, "ON_CALL_ENGINEER");
        addMember(owner, project, teammate, "ON_CALL_ENGINEER");
        addMember(owner, project, stakeholder, "STAKEHOLDER");
        return new Team(project, owner, secondOwner, onCall, teammate, stakeholder, admin);
    }

    UUID createProject(Actor admin, Actor owner) {
        HttpResponse<String> created = admin.post("/api/v1/projects",
                "{\"name\":\"Incidents " + UUID.randomUUID() + "\",\"ownerIds\":[\"" + owner.id() + "\"]}");
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        return UUID.fromString(json(created).get("id").asString());
    }

    static void addMember(Actor owner, UUID project, Actor member, String role) {
        HttpResponse<String> added = owner.post("/api/v1/projects/" + project + "/members",
                "{\"userId\":\"" + member.id() + "\",\"roles\":[\"" + role + "\"]}");
        assertThat(added.statusCode()).as(added.body()).isEqualTo(201);
    }

    Actor signIn(String name, boolean isAdmin) {
        String suffix = UUID.randomUUID().toString();
        identityProvider.signInAs(new Identity("subject-" + suffix, name, "incident-" + suffix + "@example.com"));
        TestBrowser browser = new TestBrowser(port, REGISTRATION_ID);
        assertThat(location(browser.signInWithoutForm())).doesNotContain("sign-in-error");

        UUID id = UUID.fromString(json(browser.get("/api/v1/me")).get("id").asString());
        if (isAdmin) {
            jdbcClient.sql("INSERT INTO user_role (user_id, role_code) VALUES (:id, 'ADMIN')").param("id", id).update();
        }

        JsonNode csrf = json(browser.get("/api/v1/csrf"));
        return new Actor(id, name, browser, csrf.get("headerName").asString(), csrf.get("token").asString());
    }

    public static JsonNode json(HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    public static void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.request().method() + " " + response.uri() + " " + response.body())
                .isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/json"));
        JsonNode error = json(response);
        assertThat(error.get("code").asString()).isEqualTo(code);
        assertThat(response.headers().firstValue("X-Request-ID")).hasValue(error.get("requestId").asString());
    }
}
