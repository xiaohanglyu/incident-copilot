package dev.xiaohanglyu.incidentcopilot.common.logging;

import java.util.ArrayList;
import java.util.List;

import ch.qos.logback.classic.Level;
import dev.xiaohanglyu.incidentcopilot.support.LogCapture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import static org.assertj.core.api.Assertions.assertThat;

class TransactionLoggingTest {

    private final List<String> lines = new ArrayList<>();

    @BeforeEach
    void beginTransaction() {
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void writesTheCommittedLineOnlyOnceTheTransactionCommits() {
        TransactionLogging.logAfterCommit(() -> lines.add("changed"));
        assertThat(lines).isEmpty();

        TransactionSynchronizationUtils.triggerAfterCommit();

        assertThat(lines).containsExactly("changed");
    }

    @ParameterizedTest
    @CsvSource({"0,COMMITTED", "1,ROLLED_BACK", "2,UNKNOWN"})
    void reportsHowTheTransactionEnded(int status, TransactionOutcome outcome) {
        TransactionLogging.logAfterCommit(() -> lines.add("changed"));
        TransactionLogging.logAfterCompletion(ended -> lines.add("finished " + ended));

        TransactionSynchronizationUtils.triggerAfterCompletion(status);

        assertThat(lines).containsExactly("finished " + outcome);
    }

    @Test
    void writesTheStartAtOnceAndTheOutcomeOnceTheTransactionEnds() {
        try (LogCapture logs = LogCapture.begin()) {
            TransactionLogging.logStartAndCompletion(LoggerFactory.getLogger(TransactionLoggingTest.class),
                    "Order change", "actorId={} orderId={}", "alice", 7);
            assertThat(logs.messages(Level.DEBUG, "Order change"))
                    .containsExactly("Order change started: actorId=alice orderId=7");

            TransactionSynchronizationUtils.triggerAfterCompletion(1);

            assertThat(logs.messages(Level.DEBUG, "Order change finished"))
                    .containsExactly("Order change finished: actorId=alice orderId=7 outcome=ROLLED_BACK");
        }
    }
}
