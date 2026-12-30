package dev.xiaohanglyu.incidentcopilot.agent.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dev.xiaohanglyu.incidentcopilot.agent.domain.StopReason;

/**
 * Reads one streamed model reply and lets only a final answer through.
 *
 * <p>A final answer starts with an outcome line, {@code OUTCOME: COMPLETED} or
 * {@code OUTCOME: INCONCLUSIVE}. The line itself is held back. Text without it is what the
 * model said on the way to a tool request, and is dropped. An answer that needs one starts
 * with a notice of why the investigation stopped.
 */
final class FinalAnswerReader {

    static final String INCONCLUSIVE_NOTICE = "**Inconclusive:** the available evidence does not settle the "
            + "question.\n\n";

    private static final Pattern OUTCOME_LINE = Pattern.compile("OUTCOME:\\s*(COMPLETED|INCONCLUSIVE)");

    private final String limitNotice;
    private final StringBuilder firstLine = new StringBuilder();
    private boolean isFirstLineRead;
    private boolean hasAnswerText;
    private StopReason outcome;

    /**
     * @param limitNotice what to say before a forced summary, or null when no limit was reached
     */
    FinalAnswerReader(String limitNotice) {
        this.limitNotice = limitNotice;
    }

    /**
     * The answer text this piece adds, which may be empty.
     */
    String readPiece(String piece) {
        if (isFirstLineRead) {
            return outcome == null ? "" : readAnswerText(piece);
        }

        firstLine.append(piece);
        String received = firstLine.toString().stripLeading();
        int lineEnd = received.indexOf('\n');

        if (lineEnd < 0) {
            return "";
        }

        isFirstLineRead = true;
        Matcher outcomeLine = OUTCOME_LINE.matcher(received.substring(0, lineEnd).strip());

        if (!outcomeLine.matches()) {
            return "";
        }
        outcome = StopReason.valueOf(outcomeLine.group(1));
        return readAnswerText(received.substring(lineEnd + 1));
    }

    boolean hasOutcome() {
        return outcome != null;
    }

    /**
     * Whether the reply had a valid outcome line followed by an answer.
     */
    boolean hasFinalAnswer() {
        return outcome != null && hasAnswerText;
    }

    StopReason outcome() {
        return outcome;
    }

    private String readAnswerText(String text) {
        if (hasAnswerText) {
            return text;
        }

        String answerStart = text.stripLeading();

        if (answerStart.isEmpty()) {
            return "";
        }
        hasAnswerText = true;

        if (limitNotice != null) {
            return limitNotice + answerStart;
        }
        return outcome == StopReason.INCONCLUSIVE ? INCONCLUSIVE_NOTICE + answerStart : answerStart;
    }
}
