package hu.otp.ticket.service.main.api.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

import java.util.List;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.model.ErrorMessage;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;

class MainApiExceptionHandlerTest {

    private final MainApiExceptionHandler handler = new MainApiExceptionHandler(mock(JournalService.class));

    @Test
    void shouldLogErrorIdOfResponseBody() {
        Logger logger = (Logger) LoggerFactory.getLogger(MainApiExceptionHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        ResponseEntity<ErrorMessage> response;
        try {
            response = handler.handleUnhandledException(new IllegalStateException("unexpected"));
        } finally {
            logger.detachAppender(appender);
        }

        List<ILoggingEvent> errors = appender.list.stream().filter(event -> event.getLevel() == Level.ERROR).toList();
        assertEquals(1, errors.size());
        assertEquals("Unhandled exception [" + response.getBody().getId() + "]", errors.getFirst().getFormattedMessage());
    }
}
