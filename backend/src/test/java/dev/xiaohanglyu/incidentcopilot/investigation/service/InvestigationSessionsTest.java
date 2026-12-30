package dev.xiaohanglyu.incidentcopilot.investigation.service;

import java.util.Optional;
import java.util.UUID;

import ch.qos.logback.classic.Level;
import dev.xiaohanglyu.incidentcopilot.access.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRecord;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.InvestigationSession;
import dev.xiaohanglyu.incidentcopilot.investigation.repository.InvestigationMessageRepository;
import dev.xiaohanglyu.incidentcopilot.investigation.repository.InvestigationSessionRepository;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelDefinition;
import dev.xiaohanglyu.incidentcopilot.model.exception.ModelErrors;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelCallability;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelRegistry;
import dev.xiaohanglyu.incidentcopilot.support.LogCapture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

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
 * When a session may change its model.
 */
class InvestigationSessionsTest {

    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID PROJECT = UUID.randomUUID();
    private static final UUID INCIDENT = UUID.randomUUID();
    private static final UUID SESSION = UUID.randomUUID();
    private static final UserReference INVESTIGATOR = new UserReference(ACTOR, "Investigator");
    private static final ModelDefinition OTHER_MODEL = new ModelDefinition("other-chat", null, "other-chat-v1",
            "Other chat", 8192, 512, "tokenizer", true);

    private final InvestigationAccess investigationAccess = mock(InvestigationAccess.class);
    private final InvestigationSessionRepository sessionRepository = mock(InvestigationSessionRepository.class);
    private final InvestigationMessageRepository messageRepository = mock(InvestigationMessageRepository.class);
    private final InvestigationReplies investigationReplies = mock(InvestigationReplies.class);
    private final ModelRegistry modelRegistry = mock(ModelRegistry.class);
    private final ModelCallability modelCallability = mock(ModelCallability.class);
    private final InvestigationSessions investigationSessions = new InvestigationSessions(investigationAccess,
            sessionRepository, messageRepository, investigationReplies, modelRegistry, modelCallability,
            new TransactionTemplate(mock(PlatformTransactionManager.class)));

    @BeforeEach
    void openASessionInAnActiveInvestigation() {
        TransactionSynchronizationManager.initSynchronization();
        when(investigationAccess.lockForExistingSession(ACTOR, PROJECT, INCIDENT)).thenReturn(
                new IncidentRecord(INCIDENT, "INC-1", PROJECT, null, IncidentStatus.INVESTIGATING, INVESTIGATOR,
                        INVESTIGATOR, null, null, 2));
        when(sessionRepository.find(INCIDENT, SESSION)).thenReturn(Optional.of(
                new InvestigationSession(SESSION, INCIDENT, true, "Investigation", "first-chat", INVESTIGATOR, null,
                        null, 1)));
        when(modelRegistry.findModel("other-chat")).thenReturn(Optional.of(OTHER_MODEL));
        when(sessionRepository.updateModel(SESSION, 1, "other-chat")).thenReturn(true);
    }

    @AfterEach
    void endTransaction() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void changesTheModelOnceEveryReplyIsCompleted() {
        when(messageRepository.hasPendingReply(SESSION)).thenReturn(false);

        changeModel(1);

        verify(sessionRepository).updateModel(SESSION, 1, "other-chat");
    }

    @Test
    void refusesAModelChangeWhileAReplyIsPending() {
        when(messageRepository.hasPendingReply(SESSION)).thenReturn(true);

        assertRefused(1, "REPLY_PENDING");
    }

    @Test
    void expiresAbandonedRepliesBeforeLookingForAPendingOne() {
        changeModel(1);

        InOrder order = inOrder(investigationReplies, messageRepository);
        order.verify(investigationReplies).expireAbandonedReplies(SESSION);
        order.verify(messageRepository).hasPendingReply(SESSION);
    }

    @Test
    void refusesAModelChangeFromAStaleSessionVersion() {
        assertRefused(7, "INVESTIGATION_SESSION_VERSION_CONFLICT");
    }

    @Test
    void refusesAModelThatCannotBeCalled() {
        doThrow(ModelErrors.modelUnavailable()).when(modelCallability).requireCallable(OTHER_MODEL);

        assertRefused(1, "MODEL_UNAVAILABLE");
    }

    @Test
    void logsAnUpdateOnlyOnceItIsCommitted() {
        try (LogCapture logs = LogCapture.begin()) {
            changeModel(1);
            assertThat(logs.messages(Level.INFO, "Investigation session updated")).isEmpty();

            TransactionSynchronizationUtils.triggerAfterCommit();

            assertThat(logs.messages(Level.INFO, "Investigation session updated")).hasSize(1);
        }
    }

    @Test
    void logsACreationOnlyOnceItIsCommitted() {
        when(investigationAccess.lockForNewSession(ACTOR, PROJECT, INCIDENT)).thenReturn(
                new IncidentRecord(INCIDENT, "INC-1", PROJECT, null, IncidentStatus.INVESTIGATING, INVESTIGATOR,
                        INVESTIGATOR, null, null, 2));
        when(sessionRepository.findDefault(INCIDENT)).thenReturn(Optional.empty());
        when(sessionRepository.insert(any(), anyBoolean(), any(), any(), any())).thenReturn(SESSION);
        JsonNode body = JsonMapper.shared().createObjectNode().put("modelId", "other-chat");

        try (LogCapture logs = LogCapture.begin()) {
            investigationSessions.create(ACTOR, PROJECT, INCIDENT, body);
            assertThat(logs.messages(Level.INFO, "Investigation session created")).isEmpty();

            TransactionSynchronizationUtils.triggerAfterCommit();

            assertThat(logs.messages(Level.INFO, "Investigation session created")).hasSize(1);
        }
    }

    private void changeModel(long version) {
        JsonNode body = JsonMapper.shared().createObjectNode().put("version", version).put("modelId", "other-chat");
        investigationSessions.update(ACTOR, PROJECT, INCIDENT, SESSION, body);
    }

    private void assertRefused(long version, String code) {
        assertThatThrownBy(() -> changeModel(version)).isInstanceOfSatisfying(ApiException.class,
                exception -> assertThat(exception.code()).isEqualTo(code));
        verify(sessionRepository, never()).updateModel(any(), anyLong(), any());
    }
}
