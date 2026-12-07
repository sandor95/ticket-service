package hu.otp.ticket.service.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

// NOTE: T-28: one purchase leaves lines with its trace id in all five services, the journal hop included
class TraceSystemIT extends SystemTestSupport {

    private static final String HEADER = "x-trace-id";

    private static final Duration JOURNAL_WAIT = Duration.ofSeconds(30);

    private static final Map<String, List<ServiceContainer>> SERVICES = Map.of(
            "main-api", List.of(Landscape.MAIN),
            "ticket-api", List.of(Landscape.TICKET_A, Landscape.TICKET_B),
            "core-api", List.of(Landscape.CORE_A, Landscape.CORE_B),
            "partner", List.of(Landscape.PARTNER_A, Landscape.PARTNER_B),
            "journal-api", List.of(Landscape.JOURNAL));

    @Test
    void trace1PurchaseShouldCarryTheCallersTraceIdThroughEveryService() {
        String traceId = "system-trace-" + System.nanoTime();

        Answer answer = api.reserve(User.U2000, Data.E2, Map.of(HEADER, traceId)).assertSuccess();

        assertEquals(traceId, answer.header(HEADER));
        assertEveryServiceLogged(traceId);
    }

    @Test
    void trace2PurchaseWithoutTraceIdShouldCarryTheEchoedIdThroughEveryService() {
        Answer answer = api.reserve(User.U2000, Data.E2).assertSuccess();

        String traceId = answer.header(HEADER);
        assertNotNull(traceId);
        assertEveryServiceLogged(traceId);
    }

    private static void assertEveryServiceLogged(String traceId) {
        Waits.until("a journal-api line with " + traceId, JOURNAL_WAIT,
                    () -> logged(SERVICES.get("journal-api"), traceId));
        SERVICES.forEach((service, pods) -> assertTrue(logged(pods, traceId), service + " logged no line with " + traceId));
    }

    private static boolean logged(List<ServiceContainer> pods, String traceId) {
        return pods.stream().filter(ServiceContainer::isCreated).anyMatch(pod -> pod.getLogs().contains("[" + traceId + "]"));
    }
}
