package hu.otp.ticket.service.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Timestamp;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

// NOTE: instances die or run as two pods: S8, S9, S22, S23, S24, S25
class InstanceSystemIT extends SystemTestSupport {

    @Test
    void s8TicketApiDyingAfterTheHoldShouldVoidThePaymentAndReleaseTheSeat() {
        Landscape.CORE_FAULTS.loseRequest("POST", "/pay");
        CompletableFuture<Answer> request = Timeline.meanwhile(() -> api.reserve(User.U2000, Data.E2));
        String transactionId = awaitHeld(User.U2000);

        Landscape.kill(Landscape.TICKET_A);
        request.join().assertPending();
        Landscape.CORE_FAULTS.forwardTo(Landscape.CORE_A);
        Landscape.TICKET_A.restart();

        awaitStatus(transactionId, "deleted");
        assertEquals(List.of("HELD>CANCELLING|payment voided", "CANCELLING>CANCELLED|seat released"),
                     DATA.history(transactionId).subList(2, 4));
        assertEquals("VOIDED", DATA.payment(transactionId));
        assertNull(DATA.heldBy(Data.E2));
        invariants.assertAll();
    }

    @Test
    void s9TicketApiDyingAfterThePaymentShouldSellTheSeatAfterTheRestart() {
        Landscape.CORE_FAULTS.answerLate("POST", "/pay", Timing.LOST);
        CompletableFuture<Answer> request = Timeline.meanwhile(() -> api.reserve(User.U2000, Data.E2));
        String transactionId = awaitHeld(User.U2000);
        Waits.until("the stored payment", SETTLE, () -> "PAID".equals(DATA.payment(transactionId)));

        Landscape.kill(Landscape.TICKET_A);
        request.join().assertPending();
        Landscape.CORE_FAULTS.forwardTo(Landscape.CORE_A);
        Landscape.TICKET_A.restart();

        awaitStatus(transactionId, "CONFIRMED");
        assertEquals("HELD>PAID|payment found paid", DATA.history(transactionId).get(2));
        assertEquals(transactionId, DATA.soldTo(Data.E2));
        invariants.assertAll();
    }

    @Test
    void s22TwoPaymentsOfOneCardOnTwoPodsShouldRejectTheSecond() {
        Landscape.TICKET_B.start();
        CompletableFuture<Answer> first;
        Answer second;
        try (CardPause slowPayment = new CardPause("C0003")) {
            first = Timeline.meanwhile(() -> api.reserveAt(Landscape.TICKET_A, User.U3000, Data.E2));
            awaitPaymentLock("C0003");
            second = api.reserveAt(Landscape.TICKET_B, User.U3000, Data.E3).assertError(409, 10110);
        }

        String transactionId = first.join().assertSuccess().transactionId();
        awaitStatus(second.transactionId(), "deleted");
        assertEquals("HELD>CANCELLING|payment rejected 10110", DATA.history(second.transactionId()).get(2));
        assertEquals(transactionId, DATA.soldTo(Data.E2));
        assertNull(DATA.soldTo(Data.E3));
        DATA.assertBalance("C0003", 1000);
        invariants.assertAll();
    }

    @Test
    void s23CoreApiDyingDuringPaymentShouldBlockTheCardOnlyUntilTheLockExpires() {
        Landscape.CORE_B.start();
        CompletableFuture<Answer> first;
        try (CardPause runningPayment = new CardPause("C0003")) {
            first = Timeline.meanwhile(() -> api.reserveAt(Landscape.TICKET_A, User.U3000, Data.E2));
            awaitPaymentLock("C0003");
            Landscape.kill(Landscape.CORE_A);
        }
        Landscape.CORE_FAULTS.forwardTo(Landscape.CORE_B);
        String transactionId = first.join().assertPending().transactionId();

        Answer second = api.reserveAt(Landscape.TICKET_A, User.U3000, Data.E3).assertError(409, 10110);
        Waits.until("the expiry of the payment lock", SETTLE, () -> DATA.core.queryForObject(
                "SELECT COUNT(*) FROM PAYMENT_LOCK WHERE EXPIRES_AT > NOW()", Long.class) == 0);
        Answer third = api.reserveAt(Landscape.TICKET_A, User.U3000, Data.E3).assertSuccess();

        awaitStatus(transactionId, "deleted");
        assertEquals("VOIDED", DATA.payment(transactionId));
        assertEquals(third.transactionId(), DATA.soldTo(Data.E3));
        invariants.assertAnswers(second, third);
        invariants.assertAll();
    }

    @Test
    void s24ReconcilerOnTwoPodsShouldSettleTheRowOnce() {
        Landscape.TICKET_B.start();
        Landscape.CORE_FAULTS.answerLate("POST", "/pay", Timing.LOST);

        String transactionId = api.reserve(User.U2000, Data.E2).assertPending().transactionId();
        awaitStatus(transactionId, "CONFIRMED");
        Waits.pause(Timing.minutes(3));

        assertEquals(1, Landscape.CORE_FAULTS.count("GET", "/pay/" + transactionId));
        assertEquals(1, Landscape.PARTNER_FAULTS.count("POST", "/confirm/.*"));
        assertEquals(List.of("->PENDING", "PENDING>HELD", "HELD>PAID", "PAID>CONFIRMED"), DATA.transitions(transactionId));
        invariants.assertAll();
    }

    // NOTE: pod A dies while it holds the expiry job lock: the lock row stays until its lockAtMostFor, as a crash leaves it
    @Test
    void s25ExpiryJobLockOfDeadPodShouldDelayTheExpiryOnlyUntilTheLockEnds() {
        Landscape.PARTNER_B.start();
        Timeline timeline = new Timeline();
        final String transactionId = payThenLosePartner(User.U2000, Data.E2);

        Landscape.kill(Landscape.PARTNER_A);
        final Timestamp lockedUntil = lockExpiryJobForDeadPod();
        timeline.at(40);
        Landscape.PARTNER_FAULTS.forwardTo(Landscape.PARTNER_B);
        Landscape.OUTAGES.restorePartner();

        awaitStatus(transactionId, "CONFIRMED");
        Timestamp expired = DATA.partner.queryForObject("SELECT CREATED_AT FROM TICKET_HISTORY WHERE ACTION = 'EXPIRE'",
                                                        Timestamp.class);
        Duration afterLock = Duration.between(lockedUntil.toInstant(), expired.toInstant());
        assertTrue(!afterLock.isNegative() && afterLock.compareTo(Duration.ofSeconds(3)) < 0,
                   () -> "expired at " + expired + ", lock until " + lockedUntil);
        invariants.assertAll();
    }

    // NOTE: T-31: the lock is written long before the hold expires and ends 5 s after it, so a late test step does not
    // matter. A round of partner B that was running at the write releases the lock by name, so the write is repeated
    // until the lock survives one job interval
    private Timestamp lockExpiryJobForDeadPod() {
        Timestamp lockUntil = DATA.partner.queryForObject("SELECT HOLD_EXPIRES_AT + INTERVAL 5 SECOND FROM TICKET "
                                                          + "WHERE EVENT_ID = 2 AND SEAT_ID = 1", Timestamp.class);
        Waits.until("the lock of the dead pod", SETTLE, () -> {
            DATA.partner.update("INSERT INTO SHEDLOCK (NAME, LOCK_UNTIL, LOCKED_AT, LOCKED_BY) VALUES ('partner-hold-expiry', "
                                + "?, NOW(3), 'partner-a') ON DUPLICATE KEY UPDATE LOCK_UNTIL = ?, LOCKED_AT = NOW(3), "
                                + "LOCKED_BY = 'partner-a'", lockUntil, lockUntil);
            Waits.pause(Timing.MINUTE.multipliedBy(2));
            return lockUntil.equals(DATA.partner.queryForObject("SELECT LOCK_UNTIL FROM SHEDLOCK WHERE NAME = "
                                                                + "'partner-hold-expiry'", Timestamp.class));
        });
        return lockUntil;
    }
}
