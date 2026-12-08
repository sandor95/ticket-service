package hu.otp.ticket.service.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;

@Tag("testcontainers")
@ExtendWith(ContainerLogs.class)
abstract class SystemTestSupport {

    static final Data DATA = new Data();

    // NOTE: RECONCILER_MIN_AGE, a few reconciler rounds, and a restart of a killed pod
    static final Duration SETTLE = Duration.ofSeconds(60);

    final Api api = new Api();

    final Invariants invariants = new Invariants(DATA);

    @BeforeEach
    void startFromTheInitialState() {
        Landscape.OUTAGES.restoreAll();
        for (ServiceContainer pod : List.of(Landscape.CORE_A, Landscape.PARTNER_A, Landscape.TICKET_A)) {
            if (!pod.running()) {
                pod.restart();
            }
        }
        for (ServiceContainer pod : List.of(Landscape.CORE_B, Landscape.PARTNER_B, Landscape.TICKET_B)) {
            if (pod.isCreated()) {
                pod.stop();
            }
        }
        Landscape.CORE_FAULTS.forwardTo(Landscape.CORE_A);
        Landscape.PARTNER_FAULTS.forwardTo(Landscape.PARTNER_A);
        DATA.reset();
    }

    // NOTE: settled: no reservation in a non-terminal status and no purchase lock (I10)
    void awaitSettled() {
        Waits.until("all reservations settled", SETTLE,
                    () -> DATA.ticket.queryForObject("SELECT (SELECT COUNT(*) FROM RESERVATION WHERE STATUS <> 'CONFIRMED') "
                                                     + "+ (SELECT COUNT(*) FROM RESERVATION_LOCK)", Long.class) == 0);
    }

    void awaitStatus(String transactionId, String status) {
        Waits.until(transactionId + " in " + status, SETTLE, () -> status.equals(DATA.status(transactionId)));
    }

    String awaitHeld(User user) {
        Waits.until("a held reservation of " + user.id(), SETTLE, () -> heldTransaction(user) != null);
        return heldTransaction(user);
    }

    void awaitPaymentLock(String cardId) {
        Waits.until("the payment lock of " + cardId, SETTLE,
                    () -> DATA.core.queryForObject("SELECT COUNT(*) FROM PAYMENT_LOCK WHERE CARD_ID = ?", Long.class,
                                                   cardId) > 0);
    }

    // NOTE: the purchase is paid, then the partner becomes unreachable for ticket-api before the confirm call
    String payThenLosePartner(User user, long eventId) {
        // NOTE: T-31: the partner is cut while the payment is slow; 2 s leave room on a loaded machine
        Landscape.CORE_FAULTS.answerLate("POST", "/pay", Timing.SLOWER);
        CompletableFuture<Answer> request = Timeline.meanwhile(() -> api.reserve(user, eventId));
        awaitHeld(user);
        Landscape.OUTAGES.cutPartner();
        String transactionId = request.join().assertPending().transactionId();
        assertEquals("PAID", DATA.status(transactionId));
        return transactionId;
    }

    // NOTE: a definite failure after the hold: the reservation row is deleted, the seat is free again
    void assertCancelled(String transactionId, String reason) {
        awaitStatus(transactionId, "deleted");
        assertEquals(List.of("->PENDING", "PENDING>HELD", "HELD>CANCELLING", "CANCELLING>CANCELLED"),
                     DATA.transitions(transactionId));
        assertEquals("HELD>CANCELLING|" + reason, DATA.history(transactionId).get(2));
        assertNull(DATA.heldBy(Data.E2));
        assertNull(DATA.soldTo(Data.E2));
    }

    private static String heldTransaction(User user) {
        List<String> rows = DATA.ticket.queryForList("SELECT TRANSACTION_ID FROM RESERVATION WHERE USER_ID = ? "
                                                     + "AND STATUS = 'HELD'", String.class, user.id());
        return rows.isEmpty() ? null : rows.get(0);
    }
}
