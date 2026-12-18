package dev.xiaohanglyu.incidentcopilot.tool.service;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.service.ProjectAdministration;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.tool.config.ToolProperties;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.RiskLevel;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolPermission;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolPermissionTarget;
import dev.xiaohanglyu.incidentcopilot.tool.dto.ToolView;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ToolRegistryTest {

    private static final String NO_INPUT = """
            {"type": "object", "properties": {}, "additionalProperties": false}""";

    private final ProjectAdministration projectAdministration = mock(ProjectAdministration.class);

    @Test
    void listsEveryToolSortedByNameWithItsAvailability() {
        ToolRegistry registry = registry(List.of("bravo"), "charlie", "alpha", "bravo");

        PageResponse<ToolView> page = registry.listTools(Map.of());

        assertThat(page.content()).extracting(ToolView::name).containsExactly("alpha", "bravo", "charlie");
        assertThat(page.content()).extracting(ToolView::available).containsExactly(true, false, true);
        assertThat(page.totalElements()).isEqualTo(3);
        assertThat(page.size()).isEqualTo(10);
    }

    @Test
    void leavesUnavailableToolsOutOfProjectContentAndTotals() {
        ToolRegistry registry = registry(List.of("alpha", "charlie"), "alpha", "bravo", "charlie", "delta");
        UUID projectId = UUID.randomUUID();

        PageResponse<ToolView> first = registry.listProjectTools(projectId, Map.of("size", "1"));
        PageResponse<ToolView> second = registry.listProjectTools(projectId, Map.of("size", "1", "page", "1"));

        assertThat(first.content()).extracting(ToolView::name).containsExactly("bravo");
        assertThat(second.content()).extracting(ToolView::name).containsExactly("delta");
        assertThat(first.totalElements()).isEqualTo(2);
        assertThat(first.totalPages()).isEqualTo(2);
        verify(projectAdministration, times(2)).find(projectId);
    }

    @Test
    void listsNothingForAProjectWhenEveryToolIsUnavailable() {
        ToolRegistry registry = registry(List.of("alpha", "bravo"), "alpha", "bravo");

        PageResponse<ToolView> page = registry.listProjectTools(UUID.randomUUID(), Map.of());

        assertThat(page.content()).isEmpty();
        assertThat(page.totalElements()).isZero();
        assertThat(page.totalPages()).isZero();
    }

    @Test
    void answersAnUnknownProjectWithItsNotFoundError() {
        UUID projectId = UUID.randomUUID();
        ApiException notFound = ApiException.invalidRequest("stand-in");
        when(projectAdministration.find(projectId)).thenThrow(notFound);

        assertThatThrownBy(() -> registry(List.of(), "alpha").listProjectTools(projectId, Map.of()))
                .isSameAs(notFound);
    }

    @Test
    void rejectsInvalidPaginationAndUnknownParameters() {
        ToolRegistry registry = registry(List.of(), "alpha");

        for (Map<String, String> parameters : List.of(Map.of("size", "0"), Map.of("size", "101"),
                Map.of("page", "-1"), Map.of("page", "x"), Map.of("projectId", UUID.randomUUID().toString()))) {
            assertThatThrownBy(() -> registry.listTools(parameters)).as(parameters.toString())
                    .isInstanceOf(ApiException.class);
            assertThatThrownBy(() -> registry.listProjectTools(UUID.randomUUID(), parameters))
                    .as(parameters.toString()).isInstanceOf(ApiException.class);
        }
    }

    @Test
    void refusesTwoToolsWithTheSameName() {
        assertThatThrownBy(() -> registry(List.of(), "alpha", "alpha"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("alpha");
    }

    @Test
    void refusesToDisableAToolThatIsNotRegistered() {
        assertThatThrownBy(() -> registry(List.of("calculater"), "calculate"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("calculater");
    }

    @Test
    void ignoresBlanksAndSpacesAroundDisabledNames() {
        ToolProperties properties = new ToolProperties(List.of(" alpha ", ""));

        assertThat(properties.disabled()).containsExactly("alpha");
    }

    @Test
    void refusesADefinitionWithAnOpenOrUnsupportedSchema() {
        for (String schema : List.of("""
                {"type": "object", "properties": {}}""", """
                {"type": "object", "properties": {}, "additionalProperties": true}""", """
                {"type": "array", "properties": {}, "additionalProperties": false}""", """
                {"type": "object", "properties": {"a": {"type": "string", "enum": ["x"]}},
                 "additionalProperties": false}""", """
                {"type": "object", "properties": {"a": {"type": "object"}}, "additionalProperties": false}""", """
                {"type": "object", "properties": {"a": {"type": "string", "format": "email"}},
                 "additionalProperties": false}""", """
                {"type": "object", "properties": {}, "required": ["a"], "additionalProperties": false}""")) {
            assertThatThrownBy(() -> definition("alpha", schema)).as(schema)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void refusesANameThatIsNotLowerSnakeCase() {
        for (String name : List.of("Calculate", "get-time", "1st", "")) {
            assertThatThrownBy(() -> definition(name, NO_INPUT)).as(name).isInstanceOf(IllegalArgumentException.class);
        }
    }

    private ToolRegistry registry(List<String> disabled, String... names) {
        List<CopilotTool> tools = Arrays.stream(names)
                .map(name -> definition(name, NO_INPUT))
                .<CopilotTool>map(definition -> () -> definition)
                .toList();
        return new ToolRegistry(tools, new ToolProperties(disabled), projectAdministration);
    }

    private static CopilotToolDefinition definition(String name, String schema) {
        return CopilotToolDefinition.builtIn(name, "Does " + name + ".", RiskLevel.READ_ONLY, schema, List.of(
                new ToolPermission(Permission.CONTINUE_INVESTIGATION, ToolPermissionTarget.CURRENT_INCIDENT)));
    }
}
