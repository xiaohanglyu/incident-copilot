package dev.xiaohanglyu.incidentcopilot.investigation.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.investigation.domain.InvestigationMessage;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.MessageRole;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.MessageStatus;
import dev.xiaohanglyu.incidentcopilot.model.domain.ConversationTurn;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InvestigationChatTest {

    private static final UUID SESSION = UUID.randomUUID();

    @Test
    void keepsOnlyPairsWhoseReplyCompletedInOrder() {
        List<InvestigationMessage> messages = List.of(
                user(1, "Why slow?"), reply(2, MessageStatus.COMPLETE, "The database."),
                user(3, "Lost"), reply(4, MessageStatus.FAILED, ""),
                user(5, "Cut off"), reply(6, MessageStatus.INTERRUPTED, ""),
                user(7, "What next?"), reply(8, MessageStatus.COMPLETE, "Check the pool."),
                user(9, "Waiting"), reply(10, MessageStatus.PENDING, ""));

        assertThat(InvestigationChat.completedTurnsOf(messages)).extracting(turn -> turn.role() + ":" + turn.content())
                .containsExactly("USER:Why slow?", "ASSISTANT:The database.", "USER:What next?",
                        "ASSISTANT:Check the pool.");
    }

    @Test
    void sendsNothingForAnEmptySession() {
        List<ConversationTurn> turns = InvestigationChat.completedTurnsOf(List.of());

        assertThat(turns).isEmpty();
    }

    private static InvestigationMessage user(long sequence, String content) {
        return new InvestigationMessage(UUID.randomUUID(), SESSION, sequence, MessageRole.USER, content,
                MessageStatus.COMPLETE, null, Instant.EPOCH, Instant.EPOCH);
    }

    private static InvestigationMessage reply(long sequence, MessageStatus status, String content) {
        return new InvestigationMessage(UUID.randomUUID(), SESSION, sequence, MessageRole.ASSISTANT, content, status,
                "model", Instant.EPOCH, Instant.EPOCH);
    }
}
