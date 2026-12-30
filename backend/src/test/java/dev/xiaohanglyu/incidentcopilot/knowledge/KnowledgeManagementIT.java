package dev.xiaohanglyu.incidentcopilot.knowledge;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import ch.qos.logback.classic.Level;
import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers;
import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.Actor;
import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.Team;
import dev.xiaohanglyu.incidentcopilot.support.FakeOidcProvider;
import dev.xiaohanglyu.incidentcopilot.support.LogCapture;
import dev.xiaohanglyu.incidentcopilot.support.SharedSessionContainers;
import dev.xiaohanglyu.incidentcopilot.support.TestBrowser;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.assertError;
import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.json;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Knowledge bases and drafts over real sessions: spec 016's API and access rules.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ImportTestcontainers(SharedSessionContainers.class)
class KnowledgeManagementIT {

    private static final FakeOidcProvider identityProvider = FakeOidcProvider
            .start(IncidentTestUsers.REGISTRATION_ID);

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbcClient;

    private IncidentTestUsers users;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        identityProvider.properties().forEach((name, value) -> registry.add(name, () -> value));
    }

    @BeforeEach
    void createUsers() {
        users = new IncidentTestUsers(port, identityProvider, jdbcClient);
    }

    @AfterEach
    void resetProvider() {
        identityProvider.reset();
    }

    @AfterAll
    static void stopProvider() {
        identityProvider.close();
    }

    // Knowledge bases

    @Test
    void startsAProjectWithNoBasesUntilAManagerCreatesOne() {
        Team team = users.team();
        assertThat(json(team.owner().get(bases(team))).get("totalElements").asLong()).isZero();

        HttpResponse<String> created = team.owner().post(bases(team),
                "{\"name\":\"Operations\",\"description\":\"Runbooks\"}");

        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        JsonNode base = json(created);
        assertThat(created.headers().firstValue("Location")).hasValueSatisfying(
                location -> assertThat(location).endsWith(basePath(team, base)));
        assertThat(base.get("projectId").asString()).isEqualTo(team.project().toString());
        assertThat(base.get("description").asString()).isEqualTo("Runbooks");
        assertThat(base.get("enabled").asBoolean()).isTrue();
        assertThat(base.get("documentCount").asLong()).isZero();
        assertThat(base.get("revision").asLong()).isEqualTo(1);
        assertThat(base.get("createdBy").get("id").asString()).isEqualTo(team.owner().id().toString());
        assertThat(json(team.admin().get(bases(team))).get("content").get(0)).isEqualTo(base);
    }

    @Test
    void keepsBaseNamesUniqueInAProjectWhateverTheirCase() {
        Team team = users.team();
        Team other = users.team();
        JsonNode base = createBase(team, "Operations");
        JsonNode guides = createBase(team, "Guides");

        assertThat(other.owner().post(bases(other), "{\"name\":\"Operations\"}").statusCode()).isEqualTo(201);
        for (Team project : List.of(team, other)) {
            assertError(project.owner().post(bases(project), "{\"name\":\"operations\"}"), 409,
                    "KNOWLEDGE_BASE_NAME_ALREADY_EXISTS");
        }
        assertError(team.owner().patch(basePath(team, guides), "{\"revision\":1,\"name\":\"OPERATIONS\"}"), 409,
                "KNOWLEDGE_BASE_NAME_ALREADY_EXISTS");
        JsonNode renamed = json(team.owner().patch(basePath(team, base), "{\"revision\":1,\"name\":\"OPERATIONS\"}"));
        assertThat(renamed.get("name").asString()).isEqualTo("OPERATIONS");

        assertThat(team.owner().delete(basePath(team, base)).statusCode()).isEqualTo(204);
        assertThat(team.owner().post(bases(team), "{\"name\":\"operations\"}").statusCode()).isEqualTo(201);
    }

    @Test
    void changesABaseOnlyFromItsCurrentRevision() {
        Team team = users.team();
        JsonNode base = createBase(team, "Operations");

        JsonNode disabled = json(team.secondOwner().patch(basePath(team, base), "{\"revision\":1,\"enabled\":false}"));
        assertError(team.owner().patch(basePath(team, base), "{\"revision\":1,\"name\":\"Mine\"}"), 409,
                "KNOWLEDGE_BASE_REVISION_CONFLICT");

        assertThat(disabled.get("enabled").asBoolean()).isFalse();
        assertThat(disabled.get("revision").asLong()).isEqualTo(2);
        assertThat(disabled.get("updatedBy").get("id").asString()).isEqualTo(team.secondOwner().id().toString());
        assertThat(json(team.owner().get(basePath(team, base)))).isEqualTo(disabled);
    }

    @Test
    void deletesABaseWithItsDocumentsAndNothingElse() {
        Team team = users.team();
        JsonNode operations = createBase(team, "Operations");
        JsonNode guides = createBase(team, "Guides");
        JsonNode failover = createDocument(team, operations, "Failover");
        createDocument(team, operations, "Rollback");
        JsonNode onboarding = createDocument(team, guides, "Onboarding");
        assertThat(json(team.owner().get(basePath(team, operations))).get("documentCount").asLong()).isEqualTo(2);

        HttpResponse<String> deleted = team.owner().delete(basePath(team, operations));

        assertThat(deleted.statusCode()).isEqualTo(204);
        assertError(team.owner().get(basePath(team, operations)), 404, "KNOWLEDGE_BASE_NOT_FOUND");
        assertError(team.owner().delete(basePath(team, operations)), 404, "KNOWLEDGE_BASE_NOT_FOUND");
        assertError(team.owner().get(documentPath(team, failover)), 404, "DOCUMENT_NOT_FOUND");
        assertError(team.owner().get(documentPath(team, failover) + "/draft"), 404, "DOCUMENT_NOT_FOUND");
        assertError(team.owner().put(documentPath(team, failover) + "/draft", draft(1, "Failover", "Late")), 404,
                "DOCUMENT_NOT_FOUND");
        JsonNode remaining = json(team.owner().get(documents(team)));
        assertThat(remaining.get("totalElements").asLong()).isEqualTo(1);
        assertThat(remaining.get("content").get(0).get("id")).isEqualTo(onboarding.get("id"));
        assertThat(jdbcClient.sql("SELECT count(*) FROM document_draft WHERE document_id = :id")
                .param("id", UUID.fromString(failover.get("id").asString())).query(Long.class).single()).isOne();
    }

    @Test
    void keepsTheBaseWhenItsDocumentsCannotBeDeleted() {
        Team team = users.team();
        JsonNode base = createBase(team, "Operations");
        JsonNode document = createDocument(team, base, "Failover");
        jdbcClient.sql("ALTER TABLE document ADD CONSTRAINT document_test_check CHECK (deleted_at IS NULL) NOT VALID")
                .update();

        try {
            assertError(team.owner().delete(basePath(team, base)), 500, "INTERNAL_ERROR");
        } finally {
            jdbcClient.sql("ALTER TABLE document DROP CONSTRAINT document_test_check").update();
        }

        assertThat(json(team.owner().get(basePath(team, base))).get("documentCount").asLong()).isEqualTo(1);
        assertThat(team.owner().get(documentPath(team, document)).statusCode()).isEqualTo(200);
    }

    // Documents and drafts

    @Test
    void createsADraftWithItsContentAndDefaults() {
        Team team = users.team();
        JsonNode base = createBase(team, "Operations");

        HttpResponse<String> created = team.owner().post(documents(team), """
                {"knowledgeBaseId":"%s","title":"Failover","description":"Database failover",
                 "tags":["database","on, call"],"body":"# Steps\\n\\n<script>alert(1)</script>"}
                """.formatted(base.get("id").asString()));

        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        JsonNode document = json(created);
        assertThat(created.headers().firstValue("Location")).hasValueSatisfying(
                location -> assertThat(location).endsWith(documentPath(team, document)));
        assertThat(document.get("status").asString()).isEqualTo("DRAFT");
        assertThat(document.get("source").asString()).isEqualTo("MANUAL");
        assertThat(document.get("type").asString()).isEqualTo("GENERAL");
        assertThat(document.get("enabled").asBoolean()).isTrue();
        assertThat(document.get("tags").get(1).asString()).isEqualTo("on, call");
        JsonNode draft = json(team.secondOwner().get(documentPath(team, document) + "/draft"));
        assertThat(draft.get("body").asString()).isEqualTo("# Steps\n\n<script>alert(1)</script>");
        assertThat(draft.get("revision").asLong()).isEqualTo(1);
        assertThat(draft.get("createdBy").get("id").asString()).isEqualTo(team.owner().id().toString());
    }

    @Test
    void refusesAStaleSaveAndKeepsTheOtherManagersChanges() {
        Team team = users.team();
        JsonNode document = createDocument(team, createBase(team, "Operations"), "Failover");
        String draftPath = documentPath(team, document) + "/draft";

        JsonNode saved = json(team.secondOwner().put(draftPath, draft(1, "Failover", "Second owner's text")));
        assertError(team.owner().put(draftPath, draft(1, "Mine", "Owner's text")), 409,
                "DOCUMENT_DRAFT_REVISION_CONFLICT");

        assertThat(saved.get("revision").asLong()).isEqualTo(2);
        assertThat(saved.get("updatedBy").get("id").asString()).isEqualTo(team.secondOwner().id().toString());
        assertThat(json(team.owner().get(draftPath))).isEqualTo(saved);
        assertThat(json(team.owner().get(documentPath(team, document))).get("revision").asLong()).isEqualTo(1);
    }

    @Test
    void letsOnlyOneOfTwoConcurrentDocumentsTakeATitle() throws Exception {
        Team team = users.team();
        JsonNode base = createBase(team, "Operations");

        for (int round = 0; round < 5; round++) {
            String title = "Failover " + round;
            CompletableFuture<HttpResponse<String>> first = CompletableFuture.supplyAsync(
                    () -> team.owner().post(documents(team), newDocument(base, title)));
            CompletableFuture<HttpResponse<String>> second = CompletableFuture.supplyAsync(
                    () -> team.secondOwner().post(documents(team), newDocument(base, title.toUpperCase())));

            assertThat(List.of(first.get().statusCode(), second.get().statusCode())).as(title)
                    .containsExactlyInAnyOrder(201, 409);
        }
        assertThat(json(team.owner().get(documents(team))).get("totalElements").asLong()).isEqualTo(5);
    }

    @Test
    void keepsTitlesUniqueWithinABaseOnSaveAndMove() {
        Team team = users.team();
        JsonNode operations = createBase(team, "Operations");
        JsonNode guides = createBase(team, "Guides");
        createDocument(team, operations, "Failover");
        JsonNode rollback = createDocument(team, operations, "Rollback");
        JsonNode elsewhere = createDocument(team, guides, "failover");

        assertError(team.owner().put(documentPath(team, rollback) + "/draft", draft(1, "FAILOVER", "")), 409,
                "DOCUMENT_TITLE_ALREADY_EXISTS");
        assertError(team.owner().patch(documentPath(team, elsewhere), moveTo(operations)), 409,
                "DOCUMENT_TITLE_ALREADY_EXISTS");

        assertThat(json(team.owner().get(documentPath(team, rollback))).get("title").asString()).isEqualTo("Rollback");
        assertThat(json(team.owner().get(documentPath(team, elsewhere)))).isEqualTo(elsewhere);
    }

    @Test
    void movesADocumentToABaseWithAiRetrievalOffAndKeepsItsDraft() {
        Team team = users.team();
        JsonNode operations = createBase(team, "Operations");
        JsonNode archive = json(team.owner().post(bases(team), "{\"name\":\"Archive\",\"enabled\":false}"));
        JsonNode document = createDocument(team, operations, "Failover");
        JsonNode draft = json(team.owner().get(documentPath(team, document) + "/draft"));

        JsonNode moved = json(team.owner().patch(documentPath(team, document), moveTo(archive)));

        assertThat(moved.get("id")).isEqualTo(document.get("id"));
        assertThat(moved.get("knowledgeBaseId")).isEqualTo(archive.get("id"));
        assertThat(moved.get("enabled").asBoolean()).isTrue();
        assertThat(json(team.owner().get(documentPath(team, document) + "/draft"))).isEqualTo(draft);
        assertThat(listed(team, operations)).isZero();
        assertThat(listed(team, archive)).isEqualTo(1);
        assertThat(json(team.owner().get(basePath(team, archive))).get("enabled").asBoolean()).isFalse();
    }

    @Test
    void refusesToMoveADocumentToAnotherProject() {
        Team team = users.team();
        Team other = users.team();
        JsonNode document = createDocument(team, createBase(team, "Operations"), "Failover");
        JsonNode foreignBase = createBase(other, "Operations");

        assertError(team.owner().patch(documentPath(team, document), moveTo(foreignBase)), 404,
                "KNOWLEDGE_BASE_NOT_FOUND");

        assertThat(json(team.owner().get(documentPath(team, document)))).isEqualTo(document);
        assertThat(listed(other, foreignBase)).isZero();
    }

    @Test
    void turnsAiRetrievalOffForOneDocumentAndKeepsItsDraftAndSiblings() {
        Team team = users.team();
        JsonNode base = createBase(team, "Operations");
        JsonNode document = createDocument(team, base, "Failover");
        JsonNode sibling = createDocument(team, base, "Rollback");
        JsonNode draft = json(team.owner().get(documentPath(team, document) + "/draft"));

        JsonNode disabled = json(team.owner().patch(documentPath(team, document), "{\"revision\":1,\"enabled\":false}"));
        assertError(team.secondOwner().patch(documentPath(team, document), "{\"revision\":1,\"enabled\":true}"), 409,
                "DOCUMENT_REVISION_CONFLICT");

        assertThat(disabled.get("enabled").asBoolean()).isFalse();
        assertThat(json(team.owner().get(documentPath(team, document)))).isEqualTo(disabled);
        assertThat(json(team.owner().get(documentPath(team, document) + "/draft"))).isEqualTo(draft);
        assertThat(json(team.owner().get(documentPath(team, sibling)))).isEqualTo(sibling);
        assertThat(json(team.owner().get(basePath(team, base))).get("enabled").asBoolean()).isTrue();
    }

    @Test
    void deletesOneDocumentAndFreesItsTitle() {
        Team team = users.team();
        JsonNode base = createBase(team, "Operations");
        JsonNode document = createDocument(team, base, "Failover");

        assertThat(team.owner().delete(documentPath(team, document)).statusCode()).isEqualTo(204);

        assertError(team.owner().get(documentPath(team, document)), 404, "DOCUMENT_NOT_FOUND");
        assertError(team.owner().delete(documentPath(team, document)), 404, "DOCUMENT_NOT_FOUND");
        assertThat(listed(team, base)).isZero();
        createDocument(team, base, "Failover");
    }

    @Test
    void pagesDocumentsAcrossTheProjectNewestChangeFirst() {
        Team team = users.team();
        JsonNode first = createDocument(team, createBase(team, "Operations"), "Failover");
        createDocument(team, createBase(team, "Guides"), "Onboarding");
        team.owner().put(documentPath(team, first) + "/draft", draft(1, "Failover", "Changed last"));

        JsonNode page = json(team.owner().get(documents(team) + "?page=0&size=1"));

        assertThat(page.get("totalElements").asLong()).isEqualTo(2);
        assertThat(page.get("content").size()).isEqualTo(1);
        assertThat(page.get("content").get(0).get("id")).isEqualTo(first.get("id"));
        assertThat(page.get("content").get(0).has("body")).isFalse();
        assertError(team.owner().get(documents(team) + "?size=101"), 400, "INVALID_REQUEST");
        assertError(team.owner().get(documents(team) + "?knowledgeBaseId=nope"), 400, "INVALID_REQUEST");
        assertError(team.owner().get(documents(team) + "?knowledgeBaseId=" + UUID.randomUUID()), 404,
                "KNOWLEDGE_BASE_NOT_FOUND");
    }

    // Publications

    @Test
    void publishesRepeatedSavesAsOneVersionAndClearsTheDraft() {
        Team team = users.team();
        JsonNode document = createDocument(team, createBase(team, "Operations"), "Failover");
        String draftPath = documentPath(team, document) + "/draft";
        team.owner().put(draftPath, draft(1, "Failover", "First"));
        team.owner().put(draftPath, draft(2, "Failover", "Second"));

        assertError(team.owner().post(versions(team, document), "{\"revision\":2}"), 409,
                "DOCUMENT_DRAFT_REVISION_CONFLICT");
        HttpResponse<String> response = team.secondOwner().post(versions(team, document), "{\"revision\":3}");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        JsonNode version = json(response);
        assertThat(response.headers().firstValue("Location")).hasValueSatisfying(
                location -> assertThat(location).endsWith(versionPath(team, document, version)));
        assertThat(version.get("versionNumber").asLong()).isEqualTo(1);
        assertThat(version.get("body").asString()).isEqualTo("Second");
        assertThat(version.get("publishedBy").get("id").asString()).isEqualTo(team.secondOwner().id().toString());
        assertThat(json(team.owner().get(versionPath(team, document, version)))).isEqualTo(version);
        assertThat(json(team.owner().get(versions(team, document))).get("totalElements").asLong()).isEqualTo(1);
        JsonNode published = json(team.owner().get(documentPath(team, document)));
        assertThat(published.get("status").asString()).isEqualTo("PUBLISHED");
        assertThat(published.get("currentVersionId")).isEqualTo(version.get("id"));
        assertThat(published.get("hasDraft").asBoolean()).isFalse();
        assertError(team.owner().post(versions(team, document), "{\"revision\":3}"), 409,
                "DOCUMENT_DRAFT_REVISION_CONFLICT");
    }

    @Test
    void showsReadersTheCurrentVersionWhileADraftIsPending() {
        Team team = users.team();
        JsonNode base = createBase(team, "Operations");
        JsonNode document = createDocument(team, base, "Failover");
        JsonNode unpublished = createDocument(team, base, "Secret plan");
        JsonNode version = publish(team, document, 1);
        JsonNode before = json(team.onCall().get(documentPath(team, document)));
        JsonNode listBefore = json(team.onCall().get(documents(team)));

        team.owner().put(documentPath(team, document) + "/draft", draft(1, "Pending title", "Pending body"));

        assertThat(before.get("title").asString()).isEqualTo("Failover");
        assertThat(before.get("body").asString()).isEqualTo("# Steps");
        assertThat(before.get("versionNumber").asLong()).isEqualTo(1);
        assertThat(before.get("hasDraft").isNull()).isTrue();
        assertThat(json(team.onCall().get(documentPath(team, document)))).isEqualTo(before);
        assertThat(json(team.onCall().get(versionPath(team, document, version)))).isEqualTo(version);
        assertThat(listBefore.get("totalElements").asLong()).isEqualTo(1);
        assertThat(json(team.onCall().get(documents(team)))).isEqualTo(listBefore);
        assertThat(json(team.onCall().get(basePath(team, base))).get("documentCount").asLong()).isEqualTo(1);
        assertThat(json(team.onCall().get(bases(team))).get("content").get(0).get("documentCount").asLong())
                .isEqualTo(1);
        assertThat(json(team.owner().get(basePath(team, base))).get("documentCount").asLong()).isEqualTo(2);
        assertError(team.onCall().get(documentPath(team, unpublished)), 404, "DOCUMENT_NOT_FOUND");
        assertError(team.onCall().get(versions(team, unpublished)), 404, "DOCUMENT_NOT_FOUND");
        assertError(team.stakeholder().get(versionPath(team, document, version)), 403, "FORBIDDEN");
        JsonNode asManager = json(team.owner().get(documentPath(team, document)));
        assertThat(asManager.get("title").asString()).isEqualTo("Failover");
        assertThat(asManager.get("hasDraft").asBoolean()).isTrue();
    }

    @Test
    void neverLetsAnEditorFromBeforeAPublicationOverwriteANewerDraft() {
        Team team = users.team();
        JsonNode document = createDocument(team, createBase(team, "Operations"), "Failover");
        String draftPath = documentPath(team, document) + "/draft";
        team.owner().put(draftPath, draft(1, "Failover", "Second"));
        publish(team, document, 2);

        JsonNode startingPoint = json(team.secondOwner().get(draftPath));
        assertThat(json(team.owner().get(documentPath(team, document))).get("hasDraft").asBoolean()).isFalse();
        JsonNode started = json(team.secondOwner().put(draftPath, draft(2, "Failover", "Third")));

        assertThat(startingPoint.get("revision").asLong()).isEqualTo(2);
        assertThat(startingPoint.get("body").asString()).isEqualTo("Second");
        assertThat(started.get("revision").asLong()).isEqualTo(3);
        for (long earlier : List.of(1L, 2L)) {
            assertError(team.owner().put(draftPath, draft(earlier, "Failover", "Late")), 409,
                    "DOCUMENT_DRAFT_REVISION_CONFLICT");
        }
        assertThat(json(team.owner().get(draftPath))).isEqualTo(started);
    }

    @Test
    void rollsBackByCopyingAnEarlierVersion() {
        Team team = users.team();
        JsonNode document = createDocument(team, createBase(team, "Operations"), "Failover");
        String draftPath = documentPath(team, document) + "/draft";
        JsonNode first = publish(team, document, 1);
        team.owner().put(draftPath, draft(1, "Switchover", "Changed"));
        String rollback = versionPath(team, document, first) + "/rollback";

        assertError(team.owner().post(rollback, "{\"revision\":2}"), 409, "DOCUMENT_DRAFT_EXISTS");
        assertThat(json(team.owner().get(draftPath)).get("body").asString()).isEqualTo("Changed");
        JsonNode second = publish(team, document, 2);
        assertError(team.owner().post(rollback, "{\"revision\":2}"), 409, "DOCUMENT_REVISION_CONFLICT");
        HttpResponse<String> response = team.owner().post(rollback, "{\"revision\":3}");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        JsonNode third = json(response);
        assertThat(third.get("versionNumber").asLong()).isEqualTo(3);
        for (String field : List.of("title", "description", "type", "tags", "body")) {
            assertThat(third.get(field)).as(field).isEqualTo(first.get(field));
        }
        JsonNode history = json(team.onCall().get(versions(team, document)));
        assertThat(history.get("content").get(0).get("id")).isEqualTo(third.get("id"));
        assertThat(history.get("content").get(1).get("id")).isEqualTo(second.get("id"));
        assertThat(history.get("content").get(2).get("id")).isEqualTo(first.get("id"));
        assertThat(json(team.onCall().get(versionPath(team, document, second)))).isEqualTo(second);
        assertError(team.owner().put(draftPath, draft(2, "Switchover", "Late")), 409,
                "DOCUMENT_DRAFT_REVISION_CONFLICT");
    }

    @Test
    void reservesTheCurrentAndThePendingTitle() {
        Team team = users.team();
        JsonNode base = createBase(team, "Operations");
        JsonNode document = createDocument(team, base, "Failover");
        JsonNode first = publish(team, document, 1);
        team.owner().put(documentPath(team, document) + "/draft", draft(1, "Switchover", ""));

        for (String title : List.of("FAILOVER", "switchover")) {
            assertError(team.owner().post(documents(team), newDocument(base, title)), 409,
                    "DOCUMENT_TITLE_ALREADY_EXISTS");
        }
        publish(team, document, 2);
        createDocument(team, base, "Failover");

        assertError(team.owner().post(versionPath(team, document, first) + "/rollback", "{\"revision\":3}"), 409,
                "DOCUMENT_TITLE_ALREADY_EXISTS");
    }

    @Test
    void keepsVersionsThroughSettingsChangesAndDeletion() {
        Team team = users.team();
        JsonNode base = createBase(team, "Operations");
        JsonNode archive = json(team.owner().post(bases(team), "{\"name\":\"Archive\",\"enabled\":false}"));
        JsonNode document = createDocument(team, base, "Failover");
        JsonNode version = publish(team, document, 1);
        String path = documentPath(team, document);

        assertThat(team.owner().patch(path, "{\"revision\":2,\"enabled\":false,\"knowledgeBaseId\":\""
                + archive.get("id").asString() + "\"}").statusCode()).isEqualTo(200);

        JsonNode asReader = json(team.onCall().get(path));
        assertThat(asReader.get("currentVersionId")).isEqualTo(version.get("id"));
        assertThat(asReader.get("versionNumber").asLong()).isEqualTo(1);
        assertThat(json(team.onCall().get(versionPath(team, document, version)))).isEqualTo(version);
        assertThat(team.owner().delete(basePath(team, archive)).statusCode()).isEqualTo(204);
        for (Actor actor : List.of(team.owner(), team.onCall())) {
            assertError(actor.get(path), 404, "DOCUMENT_NOT_FOUND");
            assertError(actor.get(versionPath(team, document, version)), 404, "DOCUMENT_NOT_FOUND");
        }
        assertThat(jdbcClient.sql("SELECT body FROM document_version WHERE id = :id")
                .param("id", UUID.fromString(version.get("id").asString())).query(String.class).single())
                .isEqualTo("# Steps");
    }

    @Test
    void publishesNothingWhenAStepFails() {
        Team team = users.team();
        JsonNode document = createDocument(team, createBase(team, "Operations"), "Failover");
        jdbcClient.sql("""
                ALTER TABLE document ADD CONSTRAINT document_test_check CHECK (current_version_id IS NULL) NOT VALID
                """).update();

        try {
            assertError(team.owner().post(versions(team, document), "{\"revision\":1}"), 500, "INTERNAL_ERROR");
        } finally {
            jdbcClient.sql("ALTER TABLE document DROP CONSTRAINT document_test_check").update();
        }

        assertThat(json(team.owner().get(versions(team, document))).get("totalElements").asLong()).isZero();
        assertThat(json(team.owner().get(documentPath(team, document)))).isEqualTo(document);
    }

    @Test
    void neverFindsAVersionThroughAnotherDocumentOrProject() {
        Team team = users.team();
        Team other = users.team();
        JsonNode base = createBase(team, "Operations");
        JsonNode document = createDocument(team, base, "Failover");
        JsonNode sibling = createDocument(team, base, "Rollback");
        JsonNode version = publish(team, document, 1);
        publish(team, sibling, 1);

        assertError(team.owner().get(versionPath(team, sibling, version)), 404, "DOCUMENT_VERSION_NOT_FOUND");
        assertError(team.owner().post(versionPath(team, sibling, version) + "/rollback", "{\"revision\":2}"), 404,
                "DOCUMENT_VERSION_NOT_FOUND");
        assertError(other.owner().get(versionPath(other, document, version)), 404, "DOCUMENT_NOT_FOUND");
        assertError(team.owner().post(versions(team, document), "{}"), 400, "INVALID_REQUEST");
    }

    // Access

    @Test
    void refusesEveryoneWhoDoesNotManageTheProjectsDocuments() {
        Team team = users.team();
        Team other = users.team();
        JsonNode base = createBase(team, "Operations");
        JsonNode document = createDocument(team, base, "Failover");

        for (Actor actor : List.of(team.stakeholder(), other.owner())) {
            for (String path : List.of(bases(team), basePath(team, base), documents(team),
                    documentPath(team, document), versions(team, document),
                    documents(team) + "/" + UUID.randomUUID())) {
                assertError(actor.get(path), 403, "FORBIDDEN");
            }
        }
        for (Actor actor : List.of(team.onCall(), team.stakeholder(), other.owner())) {
            assertError(actor.get(documentPath(team, document) + "/draft"), 403, "FORBIDDEN");
            assertError(actor.post(versions(team, document), "{\"revision\":1}"), 403, "FORBIDDEN");
            assertError(actor.post(versions(team, document) + "/" + UUID.randomUUID() + "/rollback",
                    "{\"revision\":1}"), 403, "FORBIDDEN");
            assertError(actor.post(bases(team), "{\"name\":\"Mine\"}"), 403, "FORBIDDEN");
            assertError(actor.patch(basePath(team, base), "{\"revision\":1,\"name\":\"Mine\"}"), 403, "FORBIDDEN");
            assertError(actor.delete(basePath(team, base)), 403, "FORBIDDEN");
            assertError(actor.post(documents(team), newDocument(base, "Mine")), 403, "FORBIDDEN");
            assertError(actor.patch(documentPath(team, document), "{\"revision\":1,\"enabled\":false}"), 403,
                    "FORBIDDEN");
            assertError(actor.put(documentPath(team, document) + "/draft", draft(1, "Mine", "")), 403, "FORBIDDEN");
            assertError(actor.delete(documentPath(team, document)), 403, "FORBIDDEN");
        }
        assertThat(json(team.owner().get(documentPath(team, document)))).isEqualTo(document);
    }

    @Test
    void refusesAnonymousCallersAndWritesWithoutTheCsrfToken() {
        Team team = users.team();
        TestBrowser anonymous = new TestBrowser(port, IncidentTestUsers.REGISTRATION_ID);

        assertError(anonymous.get(bases(team)), 401, "UNAUTHENTICATED");
        assertError(anonymous.get(documents(team)), 401, "UNAUTHENTICATED");
        assertThat(team.owner().browser().sendJson("POST", bases(team), "{\"name\":\"Mine\"}").statusCode())
                .isEqualTo(403);
        assertThat(json(team.owner().get(bases(team))).get("totalElements").asLong()).isZero();
    }

    @Test
    void neverFindsABaseOrDocumentThroughAnotherProject() {
        Team team = users.team();
        Team other = users.team();
        JsonNode base = createBase(team, "Operations");
        JsonNode document = createDocument(team, base, "Failover");

        assertError(other.owner().get(basePath(other, base)), 404, "KNOWLEDGE_BASE_NOT_FOUND");
        assertError(other.owner().delete(basePath(other, base)), 404, "KNOWLEDGE_BASE_NOT_FOUND");
        assertError(other.owner().post(documents(other), newDocument(base, "Mine")), 404, "KNOWLEDGE_BASE_NOT_FOUND");
        assertError(other.owner().get(documentPath(other, document)), 404, "DOCUMENT_NOT_FOUND");
        assertError(other.owner().put(documentPath(other, document) + "/draft", draft(1, "Mine", "")), 404,
                "DOCUMENT_NOT_FOUND");
        assertError(other.owner().delete(documentPath(other, document)), 404, "DOCUMENT_NOT_FOUND");
        String unknownProject = "/api/v1/projects/" + UUID.randomUUID();
        assertError(team.admin().get(unknownProject + "/knowledge-bases"), 404, "PROJECT_NOT_FOUND");
        assertError(team.admin().get(unknownProject + "/documents"), 404, "PROJECT_NOT_FOUND");
        assertError(team.admin().post(unknownProject + "/knowledge-bases", "{\"name\":\"Mine\"}"), 404,
                "PROJECT_NOT_FOUND");
        assertThat(json(team.owner().get(documentPath(team, document)))).isEqualTo(document);
    }

    @Test
    void leavesADisabledProjectsKnowledgeToAdmins() {
        Team team = users.team();
        JsonNode base = createBase(team, "Operations");
        JsonNode document = createDocument(team, base, "Failover");
        assertThat(team.admin().patch("/api/v1/projects/" + team.project() + "/status", "{\"status\":\"DISABLED\"}")
                .statusCode()).isEqualTo(204);

        assertError(team.owner().get(bases(team)), 403, "FORBIDDEN");
        assertError(team.onCall().get(documents(team)), 403, "FORBIDDEN");
        assertError(team.owner().put(documentPath(team, document) + "/draft", draft(1, "Mine", "")), 403, "FORBIDDEN");
        assertThat(team.admin().put(documentPath(team, document) + "/draft", draft(1, "Failover", "By admin"))
                .statusCode()).isEqualTo(200);
        assertThat(team.admin().patch(basePath(team, base), "{\"revision\":1,\"enabled\":false}").statusCode())
                .isEqualTo(200);
    }

    @Test
    void logsCommittedChangesWithoutTheirContent() {
        Team team = users.team();

        try (LogCapture logs = LogCapture.begin()) {
            JsonNode base = createBase(team, "Secret base");
            JsonNode document = createDocument(team, base, "Secret title");
            team.owner().put(documentPath(team, document) + "/draft", draft(1, "Secret title", "Secret body"));
            team.owner().put(documentPath(team, document) + "/draft", draft(1, "Secret title", "Secret body"));
            JsonNode first = publish(team, document, 2);
            JsonNode second = json(team.owner().post(versionPath(team, document, first) + "/rollback",
                    "{\"revision\":2}"));

            String actor = "actorId=" + team.owner().id() + " projectId=" + team.project();
            String ids = actor + " knowledgeBaseId=" + base.get("id").asString();
            String documentIds = ids + " documentId=" + document.get("id").asString();
            String versionIds = actor + " documentId=" + document.get("id").asString();
            assertThat(logs.messages(Level.INFO, "actorId=")).containsExactly(
                    "Knowledge base created: " + ids + " revision=1", "Document created: " + documentIds + " revision=1",
                    "Document draft saved: " + documentIds + " revision=2",
                    "Document published: " + versionIds + " versionId=" + first.get("id").asString()
                            + " versionNumber=1",
                    "Document rolled back: " + versionIds + " fromVersionId=" + first.get("id").asString()
                            + " versionId=" + second.get("id").asString() + " versionNumber=2");
            assertThat(logs.messages(Level.DEBUG, "Document draft save finished")).hasSize(2)
                    .last().asString().endsWith("outcome=ROLLED_BACK");
            assertThat(logs.text()).doesNotContain("Secret");
        }
    }

    private static JsonNode createBase(Team team, String name) {
        HttpResponse<String> created = team.owner().post(bases(team), "{\"name\":\"" + name + "\"}");
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        return json(created);
    }

    private static JsonNode createDocument(Team team, JsonNode base, String title) {
        HttpResponse<String> created = team.owner().post(documents(team), newDocument(base, title));
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        return json(created);
    }

    private static JsonNode publish(Team team, JsonNode document, long draftRevision) {
        HttpResponse<String> published = team.owner().post(versions(team, document),
                "{\"revision\":" + draftRevision + "}");
        assertThat(published.statusCode()).as(published.body()).isEqualTo(201);
        return json(published);
    }

    private static long listed(Team team, JsonNode base) {
        return json(team.owner().get(documents(team) + "?knowledgeBaseId=" + base.get("id").asString()))
                .get("totalElements").asLong();
    }

    private static String newDocument(JsonNode base, String title) {
        return "{\"knowledgeBaseId\":\"" + base.get("id").asString() + "\",\"title\":\"" + title
                + "\",\"body\":\"# Steps\"}";
    }

    private static String draft(long revision, String title, String body) {
        return "{\"revision\":" + revision + ",\"title\":\"" + title + "\",\"type\":\"RUNBOOK\",\"body\":\"" + body
                + "\"}";
    }

    private static String moveTo(JsonNode base) {
        return "{\"revision\":1,\"knowledgeBaseId\":\"" + base.get("id").asString() + "\"}";
    }

    private static String bases(Team team) {
        return "/api/v1/projects/" + team.project() + "/knowledge-bases";
    }

    private static String basePath(Team team, JsonNode base) {
        return bases(team) + "/" + base.get("id").asString();
    }

    private static String documents(Team team) {
        return "/api/v1/projects/" + team.project() + "/documents";
    }

    private static String documentPath(Team team, JsonNode document) {
        return documents(team) + "/" + document.get("id").asString();
    }

    private static String versions(Team team, JsonNode document) {
        return documentPath(team, document) + "/versions";
    }

    private static String versionPath(Team team, JsonNode document, JsonNode version) {
        return versions(team, document) + "/" + version.get("id").asString();
    }
}
