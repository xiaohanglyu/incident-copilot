package dev.xiaohanglyu.incidentcopilot.incident.dto;

import java.util.Map;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.domain.Severity;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IncidentFilterTest {

    @Test
    void setsNothingWhenNoFilterIsGiven() {
        assertThat(IncidentFilter.from(Map.of())).isEqualTo(new IncidentFilter(null, null, null, null));
        assertThat(IncidentFilter.from(Map.of("query", "  ")).query()).isNull();
    }

    @Test
    void readsEveryFilter() {
        UUID investigator = UUID.randomUUID();

        IncidentFilter filter = IncidentFilter.from(Map.of("query", " inc-0000-0000-0001 ", "status", "RESOLVED",
                "severity", "SEV2", "investigatorId", investigator.toString()));

        assertThat(filter).isEqualTo(new IncidentFilter("inc-0000-0000-0001", IncidentStatus.RESOLVED, Severity.SEV2,
                investigator));
        assertThat(filter.queryAsNumber()).isEqualTo("INC-0000-0000-0001");
    }

    @Test
    void rejectsAnUnknownValue() {
        for (Map<String, String> parameters : java.util.List.of(Map.of("status", "open"), Map.of("severity", "SEV0"),
                Map.of("investigatorId", "alice"), Map.of("query", "q".repeat(IncidentFilter.MAX_QUERY_LENGTH + 1)))) {
            assertThatThrownBy(() -> IncidentFilter.from(parameters)).as(parameters.toString())
                    .isInstanceOfSatisfying(ApiException.class,
                            exception -> assertThat(exception.code()).isEqualTo(ApiException.INVALID_REQUEST));
        }
    }
}
