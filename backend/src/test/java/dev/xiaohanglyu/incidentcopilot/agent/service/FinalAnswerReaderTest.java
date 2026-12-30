package dev.xiaohanglyu.incidentcopilot.agent.service;

import java.util.List;
import java.util.stream.Collectors;

import dev.xiaohanglyu.incidentcopilot.agent.domain.StopReason;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class FinalAnswerReaderTest {

    @Test
    void holdsBackTheOutcomeLineHoweverItIsSplit() {
        FinalAnswerReader reader = new FinalAnswerReader(null);

        assertThat(readAll(reader, "\n", "OUT", "COME: COMP", "LETED", "\n\nThe pool ", "is full.\n", "Next."))
                .isEqualTo("The pool is full.\nNext.");
        assertThat(reader.outcome()).isEqualTo(StopReason.COMPLETED);
        assertThat(reader.hasFinalAnswer()).isTrue();
    }

    @Test
    void saysWhyAnInconclusiveAnswerStopped() {
        FinalAnswerReader reader = new FinalAnswerReader(null);

        assertThat(readAll(reader, "OUTCOME: INCONCLUSIVE\nNo logs."))
                .isEqualTo(FinalAnswerReader.INCONCLUSIVE_NOTICE + "No logs.");
        assertThat(reader.outcome()).isEqualTo(StopReason.INCONCLUSIVE);
    }

    @Test
    void namesOnlyTheLimitInAForcedSummary() {
        FinalAnswerReader reader = new FinalAnswerReader("Limit reached. ");

        assertThat(readAll(reader, "OUTCOME: INCONCLUSIVE\n", "No ", "logs.")).isEqualTo("Limit reached. No logs.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"The pool is full.\nOUTCOME: COMPLETED\nReally.", "OUTCOME: SOLVED\nThe pool.",
            "outcome: completed\nThe pool.", "OUTCOME: COMPLETED", "OUTCOME: COMPLETED\n  \n", ""})
    void acceptsNoAnswerWithoutAValidOutcomeLineAndText(String reply) {
        FinalAnswerReader reader = new FinalAnswerReader(null);

        assertThat(readAll(reader, reply)).isEmpty();
        assertThat(reader.hasFinalAnswer()).isFalse();
    }

    private static String readAll(FinalAnswerReader reader, String... pieces) {
        return List.of(pieces).stream().map(reader::readPiece).collect(Collectors.joining());
    }
}
