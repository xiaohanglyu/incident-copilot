package dev.xiaohanglyu.incidentcopilot.tool.builtin;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.RiskLevel;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolInputValidator;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolPermission;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolPermissionTarget;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** The six built-in tools' definitions, and what their input schemas accept. */
class BuiltInToolSchemaTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final ToolPermission CONTINUE = new ToolPermission(Permission.CONTINUE_INVESTIGATION,
            ToolPermissionTarget.CURRENT_INCIDENT);
    private static final ToolPermission VIEW = new ToolPermission(Permission.VIEW_INCIDENT,
            ToolPermissionTarget.RETURNED_INCIDENTS);
    /** A UUID v7, as the database gives an incident and search_incidents returns it. */
    private static final String INCIDENT_ID = "019b2a4c-7e1f-7c3a-9d2e-4f5a6b7c8d9e";

    private final Map<String, CopilotToolDefinition> tools = List.<CopilotTool>of(new GetCurrentTimeTool(),
            new CalculateTool(), new ConvertTimestampTool(), new GetIncidentTool(), new SearchIncidentsTool(),
            new GetIncidentTimelineTool()).stream()
            .map(CopilotTool::definition)
            .collect(Collectors.toMap(CopilotToolDefinition::name, Function.identity()));

    @Test
    void definesSixAvailableReadOnlyBuiltInTools() {
        assertThat(tools).containsOnlyKeys("get_current_time", "calculate", "convert_timestamp", "get_incident",
                "search_incidents", "get_incident_timeline");
        assertThat(tools.values()).allSatisfy(tool -> {
            assertThat(tool.source()).isEqualTo(ToolSource.BUILT_IN);
            assertThat(tool.riskLevel()).isEqualTo(RiskLevel.READ_ONLY);
            assertThat(tool.available()).isTrue();
            assertThat(tool.description()).isNotBlank();
        });
    }

    @Test
    void addsViewIncidentOnlyToTheThreeIncidentTools() {
        for (String name : List.of("get_current_time", "calculate", "convert_timestamp")) {
            assertThat(tools.get(name).requiredPermissions()).as(name).containsExactly(CONTINUE);
        }
        for (String name : List.of("get_incident", "search_incidents", "get_incident_timeline")) {
            assertThat(tools.get(name).requiredPermissions()).as(name).containsExactly(CONTINUE, VIEW);
        }
    }

    @Test
    void acceptsAnEmptyTimeRequestAndATimeZone() {
        assertAccepted("get_current_time", "{}");
        assertAccepted("get_current_time", "{\"timeZone\":\"Europe/Berlin\"}");
        assertAccepted("get_current_time", "{\"timeZone\":\"America/Argentina/Buenos_Aires\"}");
        assertRejected("get_current_time", "{\"timeZone\":42}");
        assertRejected("get_current_time", "{\"timeZone\":\"\"}");
    }

    @Test
    void requiresATimestampInUnixSecondsOrIsoWithAnOffset() {
        assertRejected("convert_timestamp", "{}");
        assertRejected("convert_timestamp", "{\"timeZone\":\"UTC\"}");
        assertAccepted("convert_timestamp", "{\"timestamp\":1767225600}");
        assertAccepted("convert_timestamp", "{\"timestamp\":\"2026-01-01T00:00:00Z\"}");
        assertAccepted("convert_timestamp", "{\"timestamp\":\"2026-01-01T08:00:00.123+08:00\",\"timeZone\":\"Asia/Shanghai\"}");
        assertRejected("convert_timestamp", "{\"timestamp\":\"2026-01-01T00:00:00\"}");
        assertRejected("convert_timestamp", "{\"timestamp\":1767225600.5}");
        assertRejected("convert_timestamp", "{\"timestamp\":true}");
    }

    @Test
    void acceptsArithmeticExpressions() {
        assertAccepted("calculate", "{\"expression\":\"(1200 - 950) / 1200 * 100\"}");
        assertAccepted("calculate", "{\"expression\":\"-2.5*4\"}");
        assertRejected("calculate", "{}");
    }

    @ParameterizedTest
    @ValueSource(strings = { "eval(1)", "Math.pow(2, 3)", "1 % 2", "1e3", "()", "", "1;2", "x + 1" })
    void rejectsAnythingButNumbersParenthesesAndTheFourOperators(String expression) {
        assertRejected("calculate", JSON.createObjectNode().put("expression", expression).toString());
    }

    @Test
    void rejectsABlankSearchAndACallerSuppliedProject() {
        assertAccepted("search_incidents", "{\"query\":\"checkout latency\"}");
        assertAccepted("search_incidents", "{\"query\":\"INC-0000-0000-0001\",\"page\":1,\"size\":100}");
        assertRejected("search_incidents", "{}");
        assertRejected("search_incidents", "{\"query\":\"\"}");
        assertRejected("search_incidents", "{\"query\":\"   \"}");
        assertRejected("search_incidents", "{\"query\":\"latency\",\"projectId\":\"" + UUID.randomUUID() + "\"}");
        assertRejected("search_incidents", "{\"query\":\"latency\",\"page\":-1}");
        assertRejected("search_incidents", "{\"query\":\"latency\",\"size\":0}");
        assertRejected("search_incidents", "{\"query\":\"latency\",\"size\":101}");
        assertRejected("search_incidents", "{\"query\":\"latency\",\"size\":\"10\"}");
    }

    @Test
    void acceptsTheIncidentIdThatSearchReturnsForDetailsAndTimeline() {
        for (String name : List.of("get_incident", "get_incident_timeline")) {
            assertAccepted(name, "{\"incidentId\":\"" + INCIDENT_ID + "\"}");
            assertRejected(name, "{}");
            assertRejected(name, "{\"incidentId\":\"INC-0000-0000-0001\"}");
            assertRejected(name, "{\"incidentId\":\"" + INCIDENT_ID + "\",\"projectId\":\"" + UUID.randomUUID() + "\"}");
        }
        assertAccepted("get_incident_timeline", "{\"incidentId\":\"" + INCIDENT_ID + "\",\"page\":2,\"size\":50}");
        assertRejected("get_incident", "{\"incidentId\":\"" + INCIDENT_ID + "\",\"page\":0}");
    }

    @Test
    void rejectsUndeclaredInputsInEverySchema() {
        for (CopilotToolDefinition tool : tools.values()) {
            assertThat(tool.inputSchema().get("additionalProperties").asBoolean()).as(tool.name()).isFalse();
            assertThat(ToolInputValidator.findProblems(tool.inputSchema(),
                    JSON.readTree("{\"projectId\":\"" + UUID.randomUUID() + "\"}")))
                    .as(tool.name()).anySatisfy(problem -> assertThat(problem).contains("projectId"));
        }
    }

    @Test
    void rejectsAnInputThatIsNotAnObject() {
        assertRejected("get_current_time", "[]");
        assertRejected("get_current_time", "\"now\"");
    }

    private void assertAccepted(String tool, String input) {
        assertThat(ToolInputValidator.findProblems(tools.get(tool).inputSchema(), JSON.readTree(input)))
                .as(tool + " " + input).isEmpty();
    }

    private void assertRejected(String tool, String input) {
        assertThat(ToolInputValidator.findProblems(tools.get(tool).inputSchema(), JSON.readTree(input)))
                .as(tool + " " + input).isNotEmpty();
    }
}
