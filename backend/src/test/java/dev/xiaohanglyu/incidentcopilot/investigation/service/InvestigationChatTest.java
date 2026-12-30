package dev.xiaohanglyu.incidentcopilot.investigation.service;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

import ch.qos.logback.classic.Level;
import dev.xiaohanglyu.incidentcopilot.access.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.common.filter.RequestId;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRecord;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRepository;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentManagement;
import dev.xiaohanglyu.incidentcopilot.investigation.repository.InvestigationMessageRepository;
import dev.xiaohanglyu.incidentcopilot.investigation.repository.InvestigationSessionRepository;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelDefinition;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelCallability;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelRegistry;
import dev.xiaohanglyu.incidentcopilot.support.LogCapture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * When an accepted first message is logged.
 */
class InvestigationChatTest {

    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID PROJECT = UUID.randomUUID();
    private static final UUID INCIDENT = UUID.randomUUID();
    private static final UserReference INVESTIGATOR = new UserReference(ACTOR, "Investigator");
    private static final ModelDefinition MODEL = new ModelDefinition("first-chat", null, "first-chat-v1",
            "First chat", 8192, 512, "tokenizer", true);

    private final InvestigationAccess investigationAccess = mock(InvestigationAccess.class);
    private final InvestigationSessionRepository sessionRepository = mock(InvestigationSessionRepository.class);
    private final InvestigationMessageRepository messageRepository = mock(InvestigationMessageRepository.class);
    private final ModelRegistry modelRegistry = mock(ModelRegistry.class);
    private final InvestigationChat investigationChat = new InvestigationChat(investigationAccess,
            mock(IncidentRepository.class), mock(IncidentManagement.class), sessionRepository, messageRepository,
            mock(InvestigationReplies.class), mock(InvestigationContext.class), modelRegistry,
            mock(ModelCallability.class), new TransactionTemplate(mock(PlatformTransactionManager.class)),
            Clock.systemUTC());

    @BeforeEach
    void openAnInvestigationWithoutSessions() {
        TransactionSynchronizationManager.initSynchronization();
        MDC.put(RequestId.MDC_KEY, UUID.randomUUID().toString());
        when(investigationAccess.lockForNewSession(ACTOR, PROJECT, INCIDENT)).thenReturn(
                new IncidentRecord(INCIDENT, "INC-1", PROJECT, null, IncidentStatus.INVESTIGATING, INVESTIGATOR,
                        INVESTIGATOR, null, null, 2));
        when(sessionRepository.findDefault(INCIDENT)).thenReturn(Optional.empty());
        when(sessionRepository.insert(any(), anyBoolean(), any(), any(), any())).thenReturn(UUID.randomUUID());
        when(messageRepository.insertPair(any(), any(), any())).thenReturn(UUID.randomUUID());
        when(modelRegistry.findModel("first-chat")).thenReturn(Optional.of(MODEL));
    }

    @AfterEach
    void endTransaction() {
        TransactionSynchronizationManager.clearSynchronization();
        MDC.remove(RequestId.MDC_KEY);
    }

    @Test
    void logsTheSessionAndMessageOnlyOnceTheyAreCommitted() {
        try (LogCapture logs = LogCapture.begin()) {
            sendFirstMessage();
            assertThat(logs.messages(Level.INFO, "Investigation")).isEmpty();

            TransactionSynchronizationUtils.triggerAfterCommit();

            assertThat(logs.messages(Level.INFO, "Investigation session created")).hasSize(1);
            assertThat(logs.messages(Level.INFO, "Investigation message accepted")).hasSize(1);
        }
    }

    @Test
    void logsOnlyTheOutcomeWhenTheMessageIsRolledBack() {
        try (LogCapture logs = LogCapture.begin()) {
            sendFirstMessage();

            TransactionSynchronizationUtils.triggerAfterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);

            assertThat(logs.messages(Level.INFO, "Investigation")).isEmpty();
            assertThat(logs.messages(Level.DEBUG, "Investigation message acceptance")).containsExactly(
                    "Investigation message acceptance started: actorId=" + ACTOR + " projectId=" + PROJECT
                            + " incidentId=" + INCIDENT,
                    "Investigation message acceptance finished: actorId=" + ACTOR + " projectId=" + PROJECT
                            + " incidentId=" + INCIDENT + " outcome=ROLLED_BACK");
        }
    }

    private void sendFirstMessage() {
        JsonNode body = JsonMapper.shared().createObjectNode().put("modelId", "first-chat").put("prompt", "Why?")
                .put("incidentVersion", 2);
        investigationChat.streamFirstMessage(ACTOR, PROJECT, INCIDENT, body);
    }
}
