package hu.otp.ticket.service.ticket.api.config;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Map;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.core.OutputStreamAppender;
import org.junit.jupiter.api.Test;

// NOTE: formats with the encoder of the service's own logback.xml, not with the test configuration
class LogPatternTest {

    private static final Path CONFIGURATION = Path.of("src/main/resources/logback.xml");

    @Test
    void shouldWriteTraceIdIntoLine() throws Exception {
        String line = format(Map.of("traceId", "pattern-trace-id"));

        assertTrue(line.contains(" [pattern-trace-id] INFO "), line);
    }

    @Test
    void shouldWriteDashWithoutTraceId() throws Exception {
        String line = format(Map.of());

        assertTrue(line.contains(" [-] INFO "), line);
    }

    private static String format(Map<String, String> mdc) throws Exception {
        LoggerContext context = new LoggerContext();
        try {
            JoranConfigurator configurator = new JoranConfigurator();
            configurator.setContext(context);
            configurator.doConfigure(CONFIGURATION.toFile());
            Logger root = context.getLogger(Logger.ROOT_LOGGER_NAME);
            OutputStreamAppender<?> appender = (OutputStreamAppender<?>) root.getAppender("STDOUT");
            PatternLayoutEncoder encoder = (PatternLayoutEncoder) appender.getEncoder();
            LoggingEvent event = new LoggingEvent(LogPatternTest.class.getName(), root, Level.INFO, "message", null, null);
            event.setMDCPropertyMap(mdc);
            return encoder.getLayout().doLayout(event);
        } finally {
            context.stop();
        }
    }
}
