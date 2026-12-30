package dev.xiaohanglyu.incidentcopilot.tool.service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.service.ProjectAdministration;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.tool.config.ToolProperties;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.dto.ToolView;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ToolRegistryTest {

    record EmptyInput() {}

    private final ProjectAdministration projectAdministration = mock(ProjectAdministration.class);

    @Test
    void listsEveryToolSortedByNameWithItsAvailability() {
        ToolCatalog catalog = catalog(List.of("bravo"), "charlie", "alpha", "bravo");

        PageResponse<ToolView> page = catalog.listTools(new PageQuery(0, 10));

        assertThat(page.content()).extracting(ToolView::name).containsExactly("alpha", "bravo", "charlie");
        assertThat(page.content()).extracting(ToolView::available).containsExactly(true, false, true);
        assertThat(page.totalElements()).isEqualTo(3);
        assertThat(page.size()).isEqualTo(10);
    }

    @Test
    void leavesUnavailableToolsOutOfProjectContentAndTotals() {
        ToolCatalog catalog = catalog(List.of("alpha", "charlie"), "alpha", "bravo", "charlie", "delta");
        UUID projectId = UUID.randomUUID();

        PageResponse<ToolView> first = catalog.listProjectTools(projectId, new PageQuery(0, 1));
        PageResponse<ToolView> second = catalog.listProjectTools(projectId, new PageQuery(1, 1));

        assertThat(first.content()).extracting(ToolView::name).containsExactly("bravo");
        assertThat(second.content()).extracting(ToolView::name).containsExactly("delta");
        assertThat(first.totalElements()).isEqualTo(2);
        assertThat(first.totalPages()).isEqualTo(2);
        verify(projectAdministration, times(2)).find(projectId);
    }

    @Test
    void listsNothingForAProjectWhenEveryToolIsUnavailable() {
        ToolCatalog catalog = catalog(List.of("alpha", "bravo"), "alpha", "bravo");

        PageResponse<ToolView> page = catalog.listProjectTools(UUID.randomUUID(), new PageQuery(0, 10));

        assertThat(page.content()).isEmpty();
        assertThat(page.totalElements()).isZero();
        assertThat(page.totalPages()).isZero();
    }

    @Test
    void answersAnUnknownProjectWithItsNotFoundError() {
        UUID projectId = UUID.randomUUID();
        ApiException notFound = ApiException.invalidRequest("stand-in");
        when(projectAdministration.find(projectId)).thenThrow(notFound);

        assertThatThrownBy(() -> catalog(List.of(), "alpha").listProjectTools(projectId, new PageQuery(0, 10)))
                .isSameAs(notFound);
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
    void rejectsAbstractInputTypesAtRegistration() {
        assertThatThrownBy(() -> new ToolSchemas().generate(Record.class))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesANameThatIsNotLowerSnakeCase() {
        for (String name : List.of("Calculate", "get-time", "1st", "")) {
            assertThatThrownBy(() -> definition(name)).as(name).isInstanceOf(IllegalArgumentException.class);
        }
    }

    private ToolCatalog catalog(List<String> disabled, String... names) {
        return new ToolCatalog(registry(disabled, names), projectAdministration);
    }

    private ToolRegistry registry(List<String> disabled, String... names) {
        List<CopilotTool<?, ?>> tools = new ArrayList<>();
        for (String name : names) {
            CopilotTool<EmptyInput, String> tool = mock();
            when(tool.inputType()).thenReturn(EmptyInput.class);
            when(tool.definition()).thenReturn(definition(name));
            tools.add(tool);
        }
        return new ToolRegistry(tools, new ToolProperties(disabled), new ToolSchemas());
    }

    private static CopilotToolDefinition definition(String name) {
        return CopilotToolDefinition.builtIn(name, "Does " + name + ".", CopilotToolDefinition.GENERAL);
    }
}
