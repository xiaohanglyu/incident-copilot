package dev.xiaohanglyu.incidentcopilot.common.logging;

import java.util.Arrays;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Holds log lines back until the current transaction ends, so that no line reports a
 * change that a later step rolled back.
 *
 * <p>Every method must be called inside a transaction. When transactions are nested, the
 * line waits for the outermost one.
 */
public final class TransactionLogging {

    private TransactionLogging() {
    }

    /**
     * Writes the line only if the transaction commits.
     */
    public static void logAfterCommit(Runnable logLine) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                logLine.run();
            }
        });
    }

    /**
     * Writes the line however the transaction ends, and tells it the outcome.
     */
    static void logAfterCompletion(Consumer<TransactionOutcome> logLine) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                logLine.accept(outcomeOf(status));
            }
        });
    }

    /**
     * Writes a DEBUG line now and another with the outcome when the transaction ends.
     *
     * @param operation what is done, such as "Knowledge base creation"
     * @param identifiers the log format of the values, such as "actorId={} projectId={}"
     */
    public static void logStartAndCompletion(Logger log, String operation, String identifiers, Object... values) {
        log.debug(operation + " started: " + identifiers, values);

        logAfterCompletion(outcome -> {
            Object[] valuesAndOutcome = Arrays.copyOf(values, values.length + 1, Object[].class);
            valuesAndOutcome[values.length] = outcome;
            log.debug(operation + " finished: " + identifiers + " outcome={}", valuesAndOutcome);
        });
    }

    private static TransactionOutcome outcomeOf(int status) {
        return switch (status) {
            case TransactionSynchronization.STATUS_COMMITTED -> TransactionOutcome.COMMITTED;
            case TransactionSynchronization.STATUS_ROLLED_BACK -> TransactionOutcome.ROLLED_BACK;
            default -> TransactionOutcome.UNKNOWN;
        };
    }
}
