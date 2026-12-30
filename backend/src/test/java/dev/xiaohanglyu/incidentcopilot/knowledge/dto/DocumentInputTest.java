package dev.xiaohanglyu.incidentcopilot.knowledge.dto;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentContent;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentType;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentInput.DraftChange;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentInput.NewDocument;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentInput.SettingsChange;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentInputTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final UUID BASE = UUID.fromString("00000000-0000-0000-0000-0000000000ba");

    @Test
    void makesANewDocumentGeneralWithoutTagsByDefault() {
        NewDocument document = DocumentInput.newDocument(
                json("{\"knowledgeBaseId\":\"" + BASE + "\",\"title\":\" Failover \",\"body\":\"\"}"));

        assertThat(document).isEqualTo(new NewDocument(BASE,
                new DocumentContent("Failover", null, DocumentType.GENERAL, List.of(), "")));
    }

    @Test
    void readsTheRevisionAPublicationExpects() {
        assertThat(DocumentInput.expectedRevision(json("{\"revision\":3}"))).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(strings = { "{}", "{\"revision\":0}", "{\"revision\":\"3\"}", "{\"revision\":3,\"title\":\"Mine\"}",
            "[]" })
    void refusesAPublicationWithoutExactlyAPositiveRevision(String body) {
        assertThatThrownBy(() -> DocumentInput.expectedRevision(json(body))).isInstanceOfSatisfying(
                ApiException.class, exception -> assertThat(exception.code()).isEqualTo("INVALID_REQUEST"));
    }

    @Test
    void keepsTheBodyExactlyAsWrittenAndRemovesRepeatedTags() {
        DraftChange change = DocumentInput.draftChange(json("""
                {"revision":2,"title":"Failover","description":" Steps ","type":"RUNBOOK",
                 "tags":[" database ","oncall","database"],"body":"  # Steps\\n\\n"}
                """));

        assertThat(change).isEqualTo(new DraftChange(2, new DocumentContent("Failover", "Steps",
                DocumentType.RUNBOOK, List.of("database", "oncall"), "  # Steps\n\n")));
    }

    @Test
    void acceptsEveryFieldAtItsLimitAndRejectsOneMore() {
        assertThat(DocumentInput.draftChange(draft(200, 200_000, 20, 50)).content().tags()).hasSize(20);

        assertInvalid(() -> DocumentInput.draftChange(draft(201, 1, 1, 10)));
        assertInvalid(() -> DocumentInput.draftChange(draft(1, 200_001, 1, 10)));
        assertInvalid(() -> DocumentInput.draftChange(draft(1, 1, 21, 10)));
        assertInvalid(() -> DocumentInput.draftChange(draft(1, 1, 1, 51)));
    }

    @ParameterizedTest
    @ValueSource(strings = { "{\"title\":\"t\",\"body\":\"\"}",
            "{\"knowledgeBaseId\":\"nope\",\"title\":\"t\",\"body\":\"\"}",
            "{\"knowledgeBaseId\":\"00000000-0000-0000-0000-0000000000ba\",\"title\":\"t\"}",
            "{\"knowledgeBaseId\":\"00000000-0000-0000-0000-0000000000ba\",\"body\":\"\"}",
            "{\"knowledgeBaseId\":\"00000000-0000-0000-0000-0000000000ba\",\"title\":\"t\",\"body\":\"\",\"type\":null}",
            "{\"knowledgeBaseId\":\"00000000-0000-0000-0000-0000000000ba\",\"title\":\"t\",\"body\":\"\",\"source\":\"UPLOAD\"}" })
    void rejectsAnInvalidNewDocument(String body) {
        assertInvalid(() -> DocumentInput.newDocument(json(body)));
    }

    @ParameterizedTest
    @ValueSource(strings = { "{\"title\":\"t\",\"type\":\"GENERAL\",\"body\":\"\"}",
            "{\"revision\":1,\"title\":\"t\",\"body\":\"\"}", "{\"revision\":1,\"title\":\"t\",\"type\":\"GENERAL\"}",
            "{\"revision\":1,\"title\":\"t\",\"type\":\"runbook\",\"body\":\"\"}",
            "{\"revision\":1,\"title\":\"t\",\"type\":\"GENERAL\",\"body\":\"a\\u0000\"}",
            "{\"revision\":1,\"title\":\"t\",\"type\":\"GENERAL\",\"body\":\"\",\"tags\":\"a\"}",
            "{\"revision\":1,\"title\":\"t\",\"type\":\"GENERAL\",\"body\":\"\",\"tags\":[\" \"]}",
            "{\"revision\":1,\"title\":\"t\",\"type\":\"GENERAL\",\"body\":\"\",\"tags\":[1]}" })
    void rejectsAnInvalidDraftSave(String body) {
        assertInvalid(() -> DocumentInput.draftChange(json(body)));
    }

    @Test
    void readsAMoveAndAnAiRetrievalChangeSeparately() {
        assertThat(DocumentInput.settingsChange(json("{\"revision\":1,\"knowledgeBaseId\":\"" + BASE + "\"}")))
                .isEqualTo(new SettingsChange(1, BASE, null));
        assertThat(DocumentInput.settingsChange(json("{\"revision\":1,\"enabled\":false}")))
                .isEqualTo(new SettingsChange(1, null, false));
    }

    @ParameterizedTest
    @ValueSource(strings = { "{\"revision\":1}", "{\"enabled\":true}", "{\"revision\":1,\"knowledgeBaseId\":null}",
            "{\"revision\":1,\"title\":\"t\"}" })
    void rejectsAnInvalidSettingsChange(String body) {
        assertInvalid(() -> DocumentInput.settingsChange(json(body)));
    }

    @Test
    void readsTheKnowledgeBaseFilter() {
        assertThat(DocumentInput.knowledgeBaseFilter(null)).isNull();
        assertThat(DocumentInput.knowledgeBaseFilter(BASE.toString())).isEqualTo(BASE);
        assertInvalid(() -> DocumentInput.knowledgeBaseFilter(""));
    }

    private static JsonNode draft(int titleLength, int bodyLength, int tagCount, int tagLength) {
        ObjectNode draft = JSON.createObjectNode().put("revision", 1).put("type", "GENERAL")
                .put("title", "t".repeat(titleLength)).put("body", "b".repeat(bodyLength));
        IntStream.range(0, tagCount).mapToObj(index -> String.format("%0" + tagLength + "d", index))
                .forEach(draft.putArray("tags")::add);
        return draft;
    }

    private static JsonNode json(String body) {
        return JSON.readTree(body);
    }

    private static void assertInvalid(Runnable read) {
        assertThatThrownBy(read::run).isInstanceOfSatisfying(ApiException.class,
                exception -> assertThat(exception.code()).isEqualTo("INVALID_REQUEST"));
    }
}
