package hu.otp.trace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class ScheduledTraceInterceptorTest {

    private final ScheduledTraceInterceptor interceptor = new ScheduledTraceInterceptor();

    private final List<String> seen = new ArrayList<>();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void shouldRunEachInvocationWithItsOwnNewId() throws Throwable {
        MethodInvocation invocation = recordingInvocation();

        Object first = interceptor.invoke(invocation);
        interceptor.invoke(invocation);

        assertSame(seen, first);
        assertEquals(2, seen.size());
        assertNotEquals(seen.get(0), seen.get(1));
        assertEquals(seen.get(0), UUID.fromString(seen.get(0)).toString());
    }

    @Test
    void shouldRestoreIdOfDirectCaller() throws Throwable {
        MDC.put(TraceIds.MDC_KEY, "caller-id");

        interceptor.invoke(recordingInvocation());

        assertNotEquals("caller-id", seen.getFirst());
        assertEquals("caller-id", TraceIds.current());
    }

    @Test
    void shouldRestoreIdOfDirectCallerWhenJobThrows() throws Throwable {
        MDC.put(TraceIds.MDC_KEY, "caller-id");
        MethodInvocation invocation = mock(MethodInvocation.class);
        when(invocation.proceed()).thenThrow(new IllegalStateException("round failed"));

        assertThrows(IllegalStateException.class, () -> interceptor.invoke(invocation));

        assertEquals("caller-id", TraceIds.current());
    }

    private MethodInvocation recordingInvocation() throws Throwable {
        MethodInvocation invocation = mock(MethodInvocation.class);
        when(invocation.proceed()).thenAnswer(call -> {
            seen.add(TraceIds.current());
            return seen;
        });
        return invocation;
    }
}
