package dev.xiaohanglyu.incidentcopilot.incident.dto;

import java.time.Instant;
import java.util.List;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentDetails;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.domain.Severity;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentInput.DetailsChange;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentInput.FieldChange;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentInput.StatusChange;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IncidentInputTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final IncidentDetails CURRENT = new IncidentDetails("Checkout errors", "Payments fail",
            Severity.SEV2, List.of("checkout"), "HTTP 502", Instant.parse("2026-12-16T08:30:00Z"), "Since deploy");

    @Test
    void acceptsAReportWithOnlyTheRequiredFields() {
        IncidentDetails details = IncidentInput.newIncident(
                json("{\"title\":\" Checkout errors \",\"description\":\"Payments fail\",\"severity\":\"SEV1\"}"));

        assertThat(details).isEqualTo(new IncidentDetails("Checkout errors", "Payments fail", Severity.SEV1,
                List.of(), null, null, null));
    }

    @Test
    void readsEveryOptionalDetail() {
        IncidentDetails details = IncidentInput.newIncident(json("""
                {"title":"Checkout errors","description":"Payments fail","severity":"SEV3",
                 "affectedServices":[" checkout ","payments","checkout"],"symptoms":"HTTP 502",
                 "occurredAt":"2026-12-16T08:30:00Z","additionalContext":"  "}
                """));

        assertThat(details.affectedServices()).containsExactly("checkout", "payments");
        assertThat(details.symptoms()).isEqualTo("HTTP 502");
        assertThat(details.occurredAt()).isEqualTo(Instant.parse("2026-12-16T08:30:00Z"));
        assertThat(details.additionalContext()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"description\":\"d\",\"severity\":\"SEV1\"}",
            "{\"title\":\"  \",\"description\":\"d\",\"severity\":\"SEV1\"}",
            "{\"title\":\"t\",\"severity\":\"SEV1\"}",
            "{\"title\":\"t\",\"description\":\"d\"}",
            "{\"title\":\"t\",\"description\":\"d\",\"severity\":\"SEV5\"}",
            "{\"title\":\"t\",\"description\":\"d\",\"severity\":\"sev1\"}",
            "{\"title\":1,\"description\":\"d\",\"severity\":\"SEV1\"}",
            "{\"title\":\"t\",\"description\":\"d\",\"severity\":\"SEV1\",\"affectedServices\":\"checkout\"}",
            "{\"title\":\"t\",\"description\":\"d\",\"severity\":\"SEV1\",\"affectedServices\":[\" \"]}",
            "{\"title\":\"t\",\"description\":\"d\",\"severity\":\"SEV1\",\"affectedServices\":[null]}",
            "{\"title\":\"t\",\"description\":\"d\",\"severity\":\"SEV1\",\"occurredAt\":\"yesterday\"}",
            "{\"title\":\"t\",\"description\":\"d\",\"severity\":\"SEV1\",\"occurredAt\":1765873800}",
            "{\"title\":\"t\",\"description\":\"d\",\"severity\":\"SEV1\",\"symptoms\":42}",
            "[]",
            "null" })
    void rejectsAnInvalidReport(String body) {
        assertInvalid(() -> IncidentInput.newIncident(json(body)));
    }

    @ParameterizedTest
    @ValueSource(strings = { "status", "id", "incidentNumber", "projectId", "createdBy", "investigatorId", "version",
            "createdAt", "unknown" })
    void rejectsAFieldTheServerDerivesOrDoesNotKnow(String field) {
        assertInvalid(() -> IncidentInput.newIncident(json(
                "{\"title\":\"t\",\"description\":\"d\",\"severity\":\"SEV1\",\"" + field + "\":\"x\"}")));
    }

    @Test
    void enforcesLengthLimits() {
        String longTitle = "t".repeat(IncidentInput.MAX_TITLE_LENGTH + 1);
        String longText = "d".repeat(IncidentInput.MAX_TEXT_LENGTH + 1);
        String longService = "s".repeat(IncidentInput.MAX_SERVICE_LENGTH + 1);
        String tooManyServices = JSON.writeValueAsString(
                java.util.stream.IntStream.rangeClosed(0, IncidentInput.MAX_SERVICES).mapToObj(i -> "s" + i).toList());

        assertInvalid(() -> IncidentInput.newIncident(json(
                "{\"title\":\"" + longTitle + "\",\"description\":\"d\",\"severity\":\"SEV1\"}")));
        assertInvalid(() -> IncidentInput.newIncident(json(
                "{\"title\":\"t\",\"description\":\"" + longText + "\",\"severity\":\"SEV1\"}")));
        assertInvalid(() -> IncidentInput.newIncident(json(
                "{\"title\":\"t\",\"description\":\"d\",\"severity\":\"SEV1\",\"affectedServices\":[\"" + longService
                        + "\"]}")));
        assertInvalid(() -> IncidentInput.newIncident(json(
                "{\"title\":\"t\",\"description\":\"d\",\"severity\":\"SEV1\",\"affectedServices\":" + tooManyServices
                        + "}")));
        assertThat(IncidentInput.newIncident(json("{\"title\":\"" + "t".repeat(IncidentInput.MAX_TITLE_LENGTH)
                + "\",\"description\":\"d\",\"severity\":\"SEV1\"}")).title()).hasSize(IncidentInput.MAX_TITLE_LENGTH);
    }

    @Test
    void leavesOmittedDetailsUnchangedAndClearsOptionalOnesSetToNull() {
        IncidentDetails updated = IncidentInput
                .detailsChange(json("{\"version\":3,\"severity\":\"SEV1\",\"symptoms\":null,\"affectedServices\":[]}"))
                .applyTo(CURRENT);

        assertThat(updated).isEqualTo(new IncidentDetails("Checkout errors", "Payments fail", Severity.SEV1, List.of(),
                null, Instant.parse("2026-12-16T08:30:00Z"), "Since deploy"));
    }

    @Test
    void recordsWhichDetailsWereSuppliedApartFromTheirValues() {
        DetailsChange change = IncidentInput.detailsChange(json("{\"version\":3,\"title\":\" New \",\"symptoms\":null}"));

        assertThat(change.title()).isEqualTo(FieldChange.supplied("New"));
        assertThat(change.symptoms()).isEqualTo(FieldChange.supplied(null));
        assertThat(change.description()).isEqualTo(FieldChange.omitted());
        assertThat(change.occurredAt().isSupplied()).isFalse();
    }

    @Test
    void clearsOptionalDetailsSetToNullOrBlank() {
        IncidentDetails updated = IncidentInput.detailsChange(json("""
                {"version":3,"symptoms":"  ","additionalContext":null,"occurredAt":null,"affectedServices":null}
                """)).applyTo(CURRENT);

        assertThat(updated).isEqualTo(new IncidentDetails("Checkout errors", "Payments fail", Severity.SEV2,
                List.of(), null, null, null));
    }

    @Test
    void trimsAndDeduplicatesEditedServicesInFirstSeenOrder() {
        IncidentDetails updated = IncidentInput
                .detailsChange(json("{\"version\":3,\"affectedServices\":[\" payments \",\"checkout\",\"payments\"]}"))
                .applyTo(CURRENT);

        assertThat(updated.affectedServices()).containsExactly("payments", "checkout");
    }

    @Test
    void usesTheCurrentValueOnlyWhenAFieldIsOmitted() {
        FieldChange<String> omitted = FieldChange.omitted();

        assertThat(omitted.applyTo("current")).isEqualTo("current");
        assertThat(FieldChange.supplied((String) null).applyTo("current")).isNull();
    }

    @Test
    void readsTheExpectedVersionOfADetailChange() {
        assertThat(IncidentInput.detailsChange(json("{\"version\":7,\"title\":\"New\"}")).expectedVersion())
                .isEqualTo(7);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"title\":\"New\"}",
            "{\"version\":0,\"title\":\"New\"}",
            "{\"version\":\"3\",\"title\":\"New\"}",
            "{\"version\":1.5,\"title\":\"New\"}",
            "{\"version\":3}",
            "{\"version\":3,\"title\":null}",
            "{\"version\":3,\"description\":\" \"}",
            "{\"version\":3,\"severity\":null}",
            "{\"version\":3,\"status\":\"RESOLVED\"}",
            "{\"version\":3,\"investigatorId\":\"00000000-0000-0000-0000-000000000000\"}",
            "{\"version\":3,\"occurredAt\":\"16/12/2026\"}",
            "{\"version\":3,\"occurredAt\":42}",
            "{\"version\":3,\"unknown\":\"x\"}",
            "{\"version\":3,\"affectedServices\":\"checkout\"}",
            "{\"version\":3,\"symptoms\":42}",
            "{\"version\":3,\"title\":\"New\",\"description\":null}" })
    void rejectsAnInvalidDetailChange(String body) {
        assertInvalid(() -> IncidentInput.detailsChange(json(body)));
    }

    @Test
    void readsAStatusChangeWithAndWithoutAReason() {
        assertThat(IncidentInput.statusChange(json("{\"status\":\"INVESTIGATING\",\"version\":2}")))
                .isEqualTo(new StatusChange(IncidentStatus.INVESTIGATING, 2, null));
        assertThat(IncidentInput.statusChange(json("{\"status\":\"INVESTIGATING\",\"version\":4,\"reason\":\" Errors returned \"}")))
                .isEqualTo(new StatusChange(IncidentStatus.INVESTIGATING, 4, "Errors returned"));
        assertThat(IncidentInput.statusChange(json("{\"status\":\"CLOSED\",\"version\":4,\"reason\":\"  \"}")).reason())
                .isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"version\":2}",
            "{\"status\":\"DONE\",\"version\":2}",
            "{\"status\":\"RESOLVED\"}",
            "{\"status\":\"RESOLVED\",\"version\":-1}",
            "{\"status\":\"RESOLVED\",\"version\":2,\"reason\":5}",
            "{\"status\":\"RESOLVED\",\"version\":2,\"title\":\"x\"}" })
    void rejectsAnInvalidStatusChange(String body) {
        assertInvalid(() -> IncidentInput.statusChange(json(body)));
    }

    @Test
    void limitsTheReasonLength() {
        String reason = "r".repeat(IncidentInput.MAX_REASON_LENGTH + 1);

        assertInvalid(() -> IncidentInput.statusChange(
                json("{\"status\":\"INVESTIGATING\",\"version\":2,\"reason\":\"" + reason + "\"}")));
    }

    private static JsonNode json(String text) {
        return JSON.readTree(text);
    }

    private static void assertInvalid(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class, exception -> {
            assertThat(exception.status()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(exception.code()).isEqualTo(ApiException.INVALID_REQUEST);
        });
    }
}
