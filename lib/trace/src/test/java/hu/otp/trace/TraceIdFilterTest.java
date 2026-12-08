package hu.otp.trace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class TraceIdFilterTest {

    private static final long CHAIN_MILLIS = 20;

    private final TraceIdFilter filter = new TraceIdFilter();

    private final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/reservation");

    private final MockHttpServletResponse response = new MockHttpServletResponse();

    private final List<String> seen = new ArrayList<>();

    private final FilterChain recordingChain = (req, res) -> seen.add(TraceIds.current());

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void shouldUseWellFormedHeaderInsideChainAndEchoIt() throws ServletException, IOException {
        request.addHeader(TraceIds.HEADER, "client-id-1");

        filter.doFilterInternal(request, response, recordingChain);

        assertEquals(List.of("client-id-1"), seen);
        assertEquals("client-id-1", response.getHeader(TraceIds.HEADER));
        assertEquals("client-id-1", request.getAttribute(TraceIdFilter.ATTRIBUTE));
        assertNull(TraceIds.current());
    }

    @Test
    void shouldReplaceMalformedHeaderWithNewId() throws ServletException, IOException {
        request.addHeader(TraceIds.HEADER, "bad\r\nid");

        filter.doFilterInternal(request, response, recordingChain);

        String id = response.getHeader(TraceIds.HEADER);
        assertEquals(id, UUID.fromString(id).toString());
        assertEquals(List.of(id), seen);
    }

    @Test
    void shouldGenerateIdWithoutHeader() throws ServletException, IOException {
        filter.doFilterInternal(request, response, recordingChain);

        assertEquals(1, seen.size());
        assertEquals(seen.getFirst(), response.getHeader(TraceIds.HEADER));
    }

    @Test
    void shouldRestorePreviousIdWhenChainThrows() {
        MDC.put(TraceIds.MDC_KEY, "outer");
        FilterChain failing = (req, res) -> {
            seen.add(TraceIds.current());
            throw new ServletException("chain failed");
        };

        assertThrows(ServletException.class, () -> filter.doFilterInternal(request, response, failing));

        assertNotEquals("outer", seen.getFirst());
        assertEquals("outer", TraceIds.current());
    }

    @Test
    void shouldLogOneDebugSummaryWithStatusAndDuration() throws ServletException, IOException {
        request.addHeader(TraceIds.HEADER, "summary-id");
        FilterChain answering = (req, res) -> {
            response.setStatus(202);
            sleep(CHAIN_MILLIS);
        };

        try (LogCapture capture = new LogCapture(TraceIdFilter.class)) {
            filter.doFilterInternal(request, response, answering);

            List<ILoggingEvent> events = capture.events();
            assertEquals(1, events.size());
            ILoggingEvent summary = events.getFirst();
            assertEquals(Level.DEBUG, summary.getLevel());
            assertTrue(summary.getFormattedMessage().matches("POST /reservation ended with status 202 in \\d+ ms"),
                       summary.getFormattedMessage());
            assertEquals("summary-id", summary.getMDCPropertyMap().get(TraceIds.MDC_KEY));
            long millis = (Long) summary.getArgumentArray()[3];
            assertTrue(millis >= CHAIN_MILLIS && millis < 10_000, "duration " + millis);
        }
    }

    @Test
    void shouldReuseStoredIdOnErrorDispatchWithoutSecondSummary() throws ServletException, IOException {
        request.setAttribute(TraceIdFilter.ATTRIBUTE, "first-dispatch-id");
        request.addHeader(TraceIds.HEADER, "ignored-on-redispatch");

        try (LogCapture capture = new LogCapture(TraceIdFilter.class)) {
            filter.doFilterInternal(request, response, recordingChain);

            assertTrue(capture.events().isEmpty());
        }
        assertEquals(List.of("first-dispatch-id"), seen);
        assertEquals("first-dispatch-id", response.getHeader(TraceIds.HEADER));
        assertNull(TraceIds.current());
    }

    @Test
    void shouldKeepEchoedHeaderOnErrorDispatch() throws ServletException, IOException {
        request.setAttribute(TraceIdFilter.ATTRIBUTE, "first-dispatch-id");
        response.setHeader(TraceIds.HEADER, "already-echoed");

        filter.doFilterInternal(request, response, recordingChain);

        assertEquals(List.of("already-echoed"), response.getHeaders(TraceIds.HEADER));
        assertEquals(List.of("first-dispatch-id"), seen);
    }

    @Test
    void shouldRestorePreviousIdWhenRedispatchThrows() {
        request.setAttribute(TraceIdFilter.ATTRIBUTE, "first-dispatch-id");
        FilterChain failing = (req, res) -> {
            throw new IOException("error page failed");
        };

        assertThrows(IOException.class, () -> filter.doFilterInternal(request, response, failing));

        assertNull(TraceIds.current());
    }

    @Test
    void shouldFilterErrorDispatch() {
        assertFalse(filter.shouldNotFilterErrorDispatch());
    }

    @Test
    void shouldTreatNonStringAttributeAsFirstDispatch() throws ServletException, IOException {
        Object foreign = new Object();
        request.setAttribute(TraceIdFilter.ATTRIBUTE, foreign);

        filter.doFilterInternal(request, response, recordingChain);

        assertNotEquals(foreign, request.getAttribute(TraceIdFilter.ATTRIBUTE));
        assertSame(seen.getFirst(), request.getAttribute(TraceIdFilter.ATTRIBUTE));
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
