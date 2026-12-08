package hu.otp.ticket.service.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

// NOTE: the partner or core-api is unreachable for ticket-api for minutes: S10, S11, S12, S17, S26, S28
class OutageSystemIT extends SystemTestSupport {

    @Test
    void s10SeatResoldWhileThePartnerWasDownShouldRefundThePayment() {
        Timeline timeline = new Timeline();
        String transactionId = payThenLosePartner(User.U2000, Data.E2);

        resellAt(timeline, 35);
        timeline.at(40);
        Landscape.OUTAGES.restorePartner();

        awaitStatus(transactionId, "deleted");
        assertRefunded(transactionId, "confirm rejected 90010");
        assertEquals("tx-other", DATA.soldTo(Data.E2));
        assertTrue(DATA.seatHistory(Data.E2).contains("EXPIRE|EXPIRY_JOB|" + transactionId));
        invariants.assertAll();
    }

    @Test
    void s11SeatStillFreeAfterThePartnerOutageShouldBeSold() {
        Timeline timeline = new Timeline();
        String transactionId = payThenLosePartner(User.U2000, Data.E2);

        timeline.at(40);
        assertEquals("PAID", DATA.status(transactionId));
        Landscape.OUTAGES.restorePartner();

        awaitStatus(transactionId, "CONFIRMED");
        assertEquals(List.of("HOLD|TICKET-API|" + transactionId, "EXPIRE|EXPIRY_JOB|" + transactionId,
                             "CONFIRM|TICKET-API|" + transactionId), DATA.seatHistory(Data.E2));
        assertEquals("PAID", DATA.payment(transactionId));
        invariants.assertAll();
    }

    @Test
    void s12RejectedPaymentWhileThePartnerIsDownShouldFinishTheCancelLater() {
        Timeline timeline = new Timeline();
        // NOTE: T-31: the partner is cut while the payment is slow; 2 s leave room on a loaded machine
        Landscape.CORE_FAULTS.answerLate("POST", "/pay", Timing.SLOWER);
        CompletableFuture<Answer> request = Timeline.meanwhile(() -> api.reserve(User.U1000, Data.E2));
        awaitHeld(User.U1000);
        Landscape.OUTAGES.cutPartner();
        String transactionId = request.join().assertError(400, 10101).transactionId();

        assertEquals("CANCELLING", DATA.status(transactionId));
        timeline.at(45);
        Landscape.OUTAGES.restorePartner();

        awaitStatus(transactionId, "deleted");
        assertEquals(List.of("HELD>CANCELLING|payment rejected 10101", "CANCELLING>CANCELLED|nothing to release"),
                     DATA.history(transactionId).subList(2, 4));
        assertEquals(List.of("HOLD|TICKET-API|" + transactionId, "EXPIRE|EXPIRY_JOB|" + transactionId),
                     DATA.seatHistory(Data.E2));
        invariants.assertAll();
    }

    @Test
    void s17RefundFailingAtFirstShouldBeRetriedUntilItSucceeds() {
        Timeline timeline = new Timeline();
        String transactionId = payThenLosePartner(User.U2000, Data.E2);
        resellAt(timeline, 35);

        timeline.at(40);
        Landscape.OUTAGES.cutCore();
        Landscape.OUTAGES.restorePartner();
        awaitStatus(transactionId, "REFUND_PENDING");
        timeline.at(50);
        assertEquals(List.of("REFUND_PENDING", "PAID"), List.of(DATA.status(transactionId), DATA.payment(transactionId)));
        Landscape.OUTAGES.restoreCore();

        awaitStatus(transactionId, "deleted");
        assertRefunded(transactionId, "confirm rejected 90010");
        invariants.assertAll();
    }

    @Test
    void s26EventStartedWhileThePartnerWasDownShouldRefundThePayment() {
        Timeline timeline = new Timeline();
        long eventId = DATA.createE4();
        String transactionId = payThenLosePartner(User.U2000, eventId);

        timeline.at(40);
        Landscape.OUTAGES.restorePartner();

        awaitStatus(transactionId, "deleted");
        assertRefunded(transactionId, "confirm rejected 90090");
        assertNull(DATA.soldTo(eventId));
        invariants.assertAll();
    }

    // NOTE: the order of the refund and the new payment of one card is not controlled end to end; P1 checks both orders
    @Test
    void s28RefundAndPaymentOfOneCardAtOnceShouldKeepTheBalanceExact() {
        Timeline timeline = new Timeline();
        String transactionId = payThenLosePartner(User.U3000, Data.E2);
        resellAt(timeline, 35);

        timeline.at(40);
        Landscape.OUTAGES.restorePartner();
        Answer other = api.reserve(User.U3000, Data.E3);

        awaitStatus(transactionId, "deleted");
        awaitSettled();
        assertRefunded(transactionId, "confirm rejected 90010");
        assertTrue(other.status() == 200 || Set.of(10101, 10110).contains(other.errorCode()), other::toString);
        invariants.assertAnswers(other);
        invariants.assertAll();
    }

    private void resellAt(Timeline timeline, double minutes) {
        timeline.at(minutes);
        api.otherReseller("hold", Data.E2, "tx-other");
        api.otherReseller("confirm", Data.E2, "tx-other");
    }

    private void assertRefunded(String transactionId, String reason) {
        List<String> history = DATA.history(transactionId);
        assertEquals(List.of("PAID>REFUND_PENDING|" + reason, "REFUND_PENDING>REFUNDED|payment refunded"),
                     history.subList(history.size() - 2, history.size()));
        assertEquals("REFUNDED", DATA.payment(transactionId));
    }
}
