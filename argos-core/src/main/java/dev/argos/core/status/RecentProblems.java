package dev.argos.core.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.AppenderBase;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The last warnings and errors the Core logged, for the status page, so a problem shows without access to the
 * server's log files. Kept in memory only.
 */
@Component
public class RecentProblems extends AppenderBase<ILoggingEvent> {

    static final int KEPT = 100;
    static final int MAX_MESSAGE = 500;

    /** @param level {@code WARN} or {@code ERROR} */
    public record Problem(Instant at, String level, String source, String message) {
    }

    private final Deque<Problem> problems = new ArrayDeque<>();

    RecentProblems() {
        if (LoggerFactory.getILoggerFactory() instanceof LoggerContext context) {
            setContext(context);
            setName("argos-recent-problems");
            start();
            context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(this);
        }
    }

    @Override
    protected void append(ILoggingEvent event) {
        if (!event.getLevel().isGreaterOrEqual(Level.WARN)) {
            return;
        }
        String message = event.getFormattedMessage();
        IThrowableProxy thrown = event.getThrowableProxy();
        if (thrown != null) {
            message += " (" + thrown.getClassName() + (thrown.getMessage() == null ? "" : ": " + thrown.getMessage())
                    + ")";
        }
        if (message.length() > MAX_MESSAGE) {
            message = message.substring(0, MAX_MESSAGE - 1) + "…";
        }
        String logger = event.getLoggerName();
        Problem problem = new Problem(Instant.ofEpochMilli(event.getTimeStamp()), event.getLevel().toString(),
                logger.substring(logger.lastIndexOf('.') + 1), message);
        synchronized (problems) {
            problems.addFirst(problem);
            while (problems.size() > KEPT) {
                problems.removeLast();
            }
        }
    }

    /** Newest first. */
    public List<Problem> recent() {
        synchronized (problems) {
            return List.copyOf(problems);
        }
    }

    @PreDestroy
    void detach() {
        if (getContext() instanceof LoggerContext context) {
            context.getLogger(Logger.ROOT_LOGGER_NAME).detachAppender(this);
        }
        stop();
    }
}
