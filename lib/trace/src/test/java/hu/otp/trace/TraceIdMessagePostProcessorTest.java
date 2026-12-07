package hu.otp.trace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

class TraceIdMessagePostProcessorTest {

    private final TraceIdMessagePostProcessor postProcessor = new TraceIdMessagePostProcessor();

    private final Message message = new Message(new byte[0], new MessageProperties());

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void shouldSetHeaderFromCurrentId() {
        MDC.put(TraceIds.MDC_KEY, "producer-id");

        Message processed = postProcessor.postProcessMessage(message);

        assertSame(message, processed);
        assertEquals("producer-id", processed.getMessageProperties().getHeader(TraceIds.HEADER));
    }

    @Test
    void shouldSetNoHeaderWithoutCurrentId() {
        Message processed = postProcessor.postProcessMessage(message);

        assertSame(message, processed);
        assertFalse(processed.getMessageProperties().getHeaders().containsKey(TraceIds.HEADER));
    }
}
