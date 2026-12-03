package hu.otp.ticket.service.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;

// NOTE: a request or an answer between ticket-api and core-api or the partner is lost: S6, S7, S14, S20, S21
class LostAnswerSystemIT extends SystemTestSupport {

    @Test
    void s6LostPaymentAnswerShouldBeSettledBySellingTheSeat() {
        Landscape.CORE_FAULTS.answerLate("POST", "/pay", Timing.LOST);

        Answer answer = api.reserve(User.U2000, Data.E2).assertPending();

        String transactionId = answer.transactionId();
        assertEquals("HELD", DATA.status(transactionId));
        awaitStatus(transactionId, "CONFIRMED");
        assertEquals("HELD>PAID|payment found paid", DATA.history(transactionId).get(2));
        assertEquals("PAID>CONFIRMED", DATA.transitions(transactionId).get(3));
        assertEquals(transactionId, DATA.soldTo(Data.E2));
        assertFalse(DATA.journal("RECONCILIATION").isEmpty());
        invariants.assertAll();
    }

    @Test
    void s7LostPaymentRequestShouldBeVoidedSoTheLateRequestDebitsNothing() {
        Landscape.CORE_FAULTS.loseRequest("POST", "/pay");

        String transactionId = api.reserve(User.U2000, Data.E2).assertPending().transactionId();
        awaitStatus(transactionId, "deleted");
        Answer late = api.pay(User.U2000, transactionId);

        late.assertError(409, 10107);
        assertEquals(List.of("HELD>CANCELLING|payment voided", "CANCELLING>CANCELLED|seat released"),
                     DATA.history(transactionId).subList(2, 4));
        assertEquals("VOIDED", DATA.payment(transactionId));
        assertEquals(2000, DATA.balance("C0002"));
        assertNull(DATA.heldBy(Data.E2));
        invariants.assertAll();
    }

    @Test
    void s14LostHoldAnswerShouldBeSettledByReleasingTheSeat() {
        Landscape.PARTNER_FAULTS.answerLate("POST", "/hold/.*", Timing.LOST);

        Answer answer = api.reserve(User.U2000, Data.E2).assertError(503, 20404);

        String transactionId = answer.transactionId();
        assertEquals("PENDING", DATA.status(transactionId));
        awaitStatus(transactionId, "deleted");
        assertEquals(List.of("->PENDING|request accepted", "PENDING>CANCELLING|hold outcome unknown",
                             "CANCELLING>CANCELLED|seat released"), DATA.history(transactionId));
        assertEquals(List.of("HOLD|TICKET-API|" + transactionId, "CANCEL|TICKET-API|" + transactionId),
                     DATA.seatHistory(Data.E2));
        assertEquals("none", DATA.payment(transactionId));
        invariants.assertAll();
    }

    @Test
    void s20RepeatsAfterLostPaymentAnswerShouldAnswerPendingThenTheSale() {
        Landscape.CORE_FAULTS.answerLate("POST", "/pay", Timing.LOST);
        Timeline timeline = new Timeline();
        Answer first = api.reserve(User.U2000, Data.E2).assertPending();

        timeline.at(2);
        Answer second = api.reserve(User.U2000, Data.E2).assertPending();
        awaitStatus(first.transactionId(), "CONFIRMED");
        timeline.at(10);
        Answer third = api.reserve(User.U2000, Data.E2).assertSuccess();

        assertEquals(List.of(first.transactionId(), first.transactionId()),
                     List.of(second.transactionId(), third.transactionId()));
        assertEquals("Májusi mulatság", third.text("eventName"));
        assertEquals(List.of(first.transactionId()), DATA.transactions(2000));
        invariants.assertAnswers(first, second, third);
        invariants.assertAll();
    }

    @Test
    void s21RepeatsAfterLostHoldAnswerShouldWaitForTheReleaseThenBuyAnew() {
        Landscape.PARTNER_FAULTS.answerLate("POST", "/hold/.*", Timing.LOST);
        Answer first = api.reserve(User.U2000, Data.E2).assertError(503, 20404);
        Landscape.PARTNER_FAULTS.forwardTo(Landscape.PARTNER_A);

        Answer second = api.reserve(User.U2000, Data.E2).assertError(409, 20012);
        awaitStatus(first.transactionId(), "deleted");
        Answer third = api.reserve(User.U2000, Data.E2).assertSuccess();

        assertEquals(first.transactionId(), second.transactionId());
        assertNotEquals(first.transactionId(), third.transactionId());
        assertEquals("PENDING>CANCELLING|hold outcome unknown", DATA.history(first.transactionId()).get(1));
        assertEquals(third.transactionId(), DATA.soldTo(Data.E2));
        invariants.assertAnswers(first, second, third);
        invariants.assertAll();
    }
}
