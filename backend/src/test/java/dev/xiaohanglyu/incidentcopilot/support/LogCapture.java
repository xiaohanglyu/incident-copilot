package dev.xiaohanglyu.incidentcopilot.support;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.AppenderBase;
import org.slf4j.LoggerFactory;

/**
 * Records what the application logs, DEBUG included, until closed.
 */
public final class LogCapture extends AppenderBase<ILoggingEvent> implements AutoCloseable {

    private static final String APPLICATION_PACKAGE = "dev.xiaohanglyu.incidentcopilot";

    private final List<ILoggingEvent> events = new CopyOnWriteArrayList<>();
    private final Logger applicationLogger = (Logger) LoggerFactory.getLogger(APPLICATION_PACKAGE);
    private final Level previousLevel = applicationLogger.getLevel();

    private LogCapture() {
    }

    public static LogCapture begin() {
        LogCapture capture = new LogCapture();
        capture.setContext(capture.applicationLogger.getLoggerContext());
        capture.start();
        capture.applicationLogger.addAppender(capture);
        capture.applicationLogger.setLevel(Level.DEBUG);
        return capture;
    }

    /**
     * The messages at this level that contain the text, oldest first.
     */
    public List<String> messages(Level level, String text) {
        return events.stream().filter(event -> event.getLevel() == level).map(ILoggingEvent::getFormattedMessage)
                .filter(message -> message.contains(text)).toList();
    }

    /**
     * Everything recorded, stack traces included.
     */
    public String text() {
        StringBuilder text = new StringBuilder();
        for (ILoggingEvent event : events) {
            text.append(event.getFormattedMessage()).append('\n');

            if (event.getThrowableProxy() != null) {
                text.append(ThrowableProxyUtil.asString(event.getThrowableProxy())).append('\n');
            }
        }
        return text.toString();
    }

    @Override
    public void close() {
        applicationLogger.detachAppender(this);
        applicationLogger.setLevel(previousLevel);
        stop();
    }

    @Override
    protected void append(ILoggingEvent event) {
        events.add(event);
    }
}
