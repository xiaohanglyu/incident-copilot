package dev.xiaohanglyu.incidentcopilot.mcp.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.security.AccessGuard;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpAuthenticationType;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTemplate;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTemplateVersion;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTransport;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpTemplateInput;
import dev.xiaohanglyu.incidentcopilot.mcp.repository.McpTemplateRepository;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The template lifecycle: what appends a version, what does not, and what is refused.
 */
class McpTemplateManagementTest {

    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID TEMPLATE = UUID.randomUUID();
    private static final McpTemplateInput INPUT = new McpTemplateInput("Grafana", null, null,
            McpAuthenticationType.NONE, List.of());

    private final McpTemplateRepository templateRepository = mock(McpTemplateRepository.class);
    private final AccessGuard accessGuard = mock(AccessGuard.class);
    private final McpTemplateManagement templateManagement = new McpTemplateManagement(templateRepository,
            accessGuard);

    @BeforeEach
    void beginTransactionWithATemplateAtVersionThree() {
        TransactionSynchronizationManager.initSynchronization();
        when(templateRepository.find(TEMPLATE)).thenReturn(Optional.of(new McpTemplate(TEMPLATE, "Grafana", true,
                Instant.EPOCH, Instant.EPOCH, new McpTemplateVersion(3, null, McpTransport.STREAMABLE_HTTP, null,
                        McpAuthenticationType.NONE, List.of(), null, Instant.EPOCH))));
    }

    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void startsANewTemplateAtVersionOne() {
        when(templateRepository.insert("Grafana")).thenReturn(TEMPLATE);

        templateManagement.create(ACTOR, INPUT);

        verify(templateRepository).appendVersion(TEMPLATE, 1, INPUT, ACTOR);
    }

    @Test
    void refusesANewTemplateWhoseNameIsTaken() {
        when(templateRepository.insert("Grafana")).thenThrow(new DuplicateKeyException("taken"));

        assertRefused(() -> templateManagement.create(ACTOR, INPUT), "MCP_TEMPLATE_NAME_ALREADY_EXISTS");
    }

    @Test
    void appendsTheNextVersionWhenTheLatestWasEdited() {
        templateManagement.saveEdit(ACTOR, TEMPLATE, new McpTemplateInput.Edit(3, INPUT));

        verify(templateRepository).appendVersion(TEMPLATE, 4, INPUT, ACTOR);
        verify(templateRepository, never()).updateEnabled(any(), anyBoolean());
    }

    @Test
    void refusesAnEditOfAnOlderVersion() {
        assertRefused(() -> templateManagement.saveEdit(ACTOR, TEMPLATE, new McpTemplateInput.Edit(2, INPUT)),
                "MCP_TEMPLATE_VERSION_CONFLICT");

        verify(templateRepository, never()).updateName(any(), any());
        verify(templateRepository, never()).appendVersion(any(), anyLong(), any(), any());
    }

    @Test
    void refusesARenameToATakenName() {
        doThrow(new DuplicateKeyException("taken")).when(templateRepository).updateName(TEMPLATE, "Grafana");

        assertRefused(() -> templateManagement.saveEdit(ACTOR, TEMPLATE, new McpTemplateInput.Edit(3, INPUT)),
                "MCP_TEMPLATE_NAME_ALREADY_EXISTS");

        verify(templateRepository, never()).appendVersion(any(), anyLong(), any(), any());
    }

    @Test
    void changesAvailabilityWithoutAppendingAVersion() {
        templateManagement.changeEnabled(ACTOR, TEMPLATE, false);

        verify(templateRepository).updateEnabled(TEMPLATE, false);
        verify(templateRepository, never()).appendVersion(any(), anyLong(), any(), any());
    }

    @Test
    void leavesATemplateAloneThatIsAlreadyInTheRequestedState() {
        assertThat(templateManagement.changeEnabled(ACTOR, TEMPLATE, true).enabled()).isTrue();

        verify(templateRepository, never()).updateEnabled(any(), anyBoolean());
    }

    @Test
    void refusesEveryChangeToAMissingTemplate() {
        when(templateRepository.find(TEMPLATE)).thenReturn(Optional.empty());

        assertRefused(() -> templateManagement.saveEdit(ACTOR, TEMPLATE, new McpTemplateInput.Edit(3, INPUT)),
                "MCP_TEMPLATE_NOT_FOUND");
        assertRefused(() -> templateManagement.changeEnabled(ACTOR, TEMPLATE, false), "MCP_TEMPLATE_NOT_FOUND");
        assertRefused(() -> templateManagement.delete(ACTOR, TEMPLATE), "MCP_TEMPLATE_NOT_FOUND");
        verify(templateRepository, never()).softDelete(any());
    }

    @Test
    void readsATemplateOnlyAfterLockingIt() {
        templateManagement.delete(ACTOR, TEMPLATE);

        InOrder calls = inOrder(templateRepository);
        calls.verify(templateRepository).lockForUpdate(TEMPLATE);
        calls.verify(templateRepository).find(TEMPLATE);
        calls.verify(templateRepository).softDelete(TEMPLATE);
    }

    @Test
    void rechecksTheActorBeforeEveryChange() {
        doThrow(new AccessDeniedException("Not allowed")).when(accessGuard).require(ACTOR,
                Permission.MANAGE_TOOL_INTEGRATIONS, null);

        for (ThrowingCallable change : List.<ThrowingCallable>of(() -> templateManagement.create(ACTOR, INPUT),
                () -> templateManagement.saveEdit(ACTOR, TEMPLATE, new McpTemplateInput.Edit(3, INPUT)),
                () -> templateManagement.changeEnabled(ACTOR, TEMPLATE, false),
                () -> templateManagement.delete(ACTOR, TEMPLATE))) {
            assertThatThrownBy(change).isInstanceOf(AccessDeniedException.class);
        }

        verify(templateRepository, never()).insert(any());
        verify(templateRepository, never()).lockForUpdate(any());
    }

    private static void assertRefused(ThrowingCallable change, String code) {
        assertThatThrownBy(change).isInstanceOfSatisfying(ApiException.class,
                exception -> assertThat(exception.code()).isEqualTo(code));
    }
}
