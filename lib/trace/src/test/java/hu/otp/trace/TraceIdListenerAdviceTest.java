package hu.otp.trace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

class TraceIdListenerAdviceTest {

    private static final Object CHANNEL = new Object();

    private final TraceIdListenerAdvice advice = new TraceIdListenerAdvice();

    private final AtomicReference<String> seen = new AtomicReference<>();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void shouldRunListenerWithIdOfMessageHeader() throws Throwable {
        Object result = advice.invoke(invocation(message("consumer-id")));

        assertSame(seen, result);
        assertEquals("consumer-id", seen.get());
        assertNull(TraceIds.current());
    }

    @Test
    void shouldGenerateIdForMessageWithoutHeader() throws Throwable {
        advice.invoke(invocation(new Message(new byte[0], new MessageProperties())));

        assertGeneratedId();
    }

    @Test
    void shouldReplaceMalformedHeader() throws Throwable {
        advice.invoke(invocation(message("bad\nid")));

        assertGeneratedId();
    }

    @Test
    void shouldGenerateIdForNonStringHeader() throws Throwable {
        Message message = new Message(new byte[0], new MessageProperties());
        message.getMessageProperties().setHeader(TraceIds.HEADER, 42);

        advice.invoke(invocation(message));

        assertGeneratedId();
    }

    @Test
    void shouldGenerateIdForBatch() throws Throwable {
        advice.invoke(invocation(List.of(message("batch-member-id"))));

        assertGeneratedId();
    }

    @Test
    void shouldRestorePreviousIdWhenListenerThrows() throws Throwable {
        MDC.put(TraceIds.MDC_KEY, "container-id");
        MethodInvocation invocation = mock(MethodInvocation.class);
        when(invocation.getArguments()).thenReturn(new Object[] {CHANNEL, message("consumer-id")});
        when(invocation.proceed()).thenThrow(new IllegalStateException("listener failed"));

        assertThrows(IllegalStateException.class, () -> advice.invoke(invocation));

        assertEquals("container-id", TraceIds.current());
    }

    private void assertGeneratedId() {
        assertEquals(seen.get(), UUID.fromString(seen.get()).toString());
    }

    private MethodInvocation invocation(Object data) throws Throwable {
        MethodInvocation invocation = mock(MethodInvocation.class);
        when(invocation.getArguments()).thenReturn(new Object[] {CHANNEL, data});
        when(invocation.proceed()).thenAnswer(call -> {
            seen.set(TraceIds.current());
            return seen;
        });
        return invocation;
    }

    private static Message message(String id) {
        Message message = new Message(new byte[0], new MessageProperties());
        message.getMessageProperties().setHeader(TraceIds.HEADER, id);
        return message;
    }
}
