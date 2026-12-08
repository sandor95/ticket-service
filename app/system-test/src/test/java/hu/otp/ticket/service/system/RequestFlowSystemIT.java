package hu.otp.ticket.service.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

// NOTE: scenarios answered within the request: S1 to S5, S13, S15, S16, S19, S27, and the T-29 fractional price
class RequestFlowSystemIT extends SystemTestSupport {

    @Test
    void s1HappyPathShouldSellTheSeatAndDebitTheCard() {
        Answer answer = api.reserve(User.U2000, Data.E2).assertSuccess();

        String transactionId = answer.transactionId();
        assertEquals(List.of("->PENDING", "PENDING>HELD", "HELD>PAID", "PAID>CONFIRMED"), DATA.transitions(transactionId));
        assertEquals("PAID", DATA.payment(transactionId));
        DATA.assertBalance("C0002", 0);
        assertEquals(transactionId, DATA.soldTo(Data.E2));
        assertEquals(List.of("HOLD|TICKET-API|" + transactionId, "CONFIRM|TICKET-API|" + transactionId),
                     DATA.seatHistory(Data.E2));
        invariants.assertAnswers(answer);
        invariants.assertAll();
    }

    // NOTE: T-29 step 11 (ADR-0012): once the gate is open, a fractional price is debited exactly
    @Test
    void fractionalSeatPriceShouldBeDebitedExactly() {
        DATA.setPrice(Data.E2, "1999.5");

        Answer answer = api.reserve(User.U2000, Data.E2).assertSuccess();

        assertEquals("PAID", DATA.payment(answer.transactionId()));
        assertEquals(0, new BigDecimal("1999.5").compareTo(DATA.paidAmount(answer.transactionId())));
        DATA.assertBalance("C0002", new BigDecimal("0.5"));
        invariants.assertAnswers(answer);
        invariants.assertAll();
    }

    @Test
    void s2InsufficientFundsShouldReleaseTheSeatAndAnswerTheRejection() {
        Answer answer = api.reserve(User.U1000, Data.E2).assertError(400, 10101);

        assertCancelled(answer.transactionId(), "payment rejected 10101");
        assertEquals("REJECTED", DATA.payment(answer.transactionId()));
        assertEquals(List.of("HOLD|TICKET-API|" + answer.transactionId(), "CANCEL|TICKET-API|" + answer.transactionId()),
                     DATA.seatHistory(Data.E2));
        invariants.assertAnswers(answer);
        invariants.assertAll();
    }

    @Test
    void s3CardOfAnotherUserShouldReleaseTheSeatAndAnswerTheRejection() {
        Answer answer = api.reserve(User.U2000.withCard("C0003"), Data.E2).assertError(400, 10100);

        assertCancelled(answer.transactionId(), "payment rejected 10100");
        DATA.assertBalance("C0003", 3000);
        invariants.assertAnswers(answer);
        invariants.assertAll();
    }

    @Test
    void s4SeatSoldByAnotherResellerShouldFailAtTheHold() {
        api.otherReseller("confirm", Data.E2, "tx-old");

        Answer answer = api.reserve(User.U3000, Data.E2).assertError(400, 20010);

        assertEquals(List.of("->PENDING|request accepted", "PENDING>FAILED|hold rejected 90010"),
                     DATA.history(answer.transactionId()));
        assertEquals(List.of("CONFIRM|OTHER-RESELLER|tx-old", "HOLD_REJECTED|TICKET-API|" + answer.transactionId()),
                     DATA.seatHistory(Data.E2));
        assertEquals(List.of("none", "tx-old"), List.of(DATA.payment(answer.transactionId()), DATA.soldTo(Data.E2)));
        invariants.assertAnswers(answer);
        invariants.assertAll();
    }

    @Test
    void s5TwoBuyersOfOneSeatShouldLetExactlyOneBuy() {
        CompletableFuture<Answer> first = Timeline.meanwhile(() -> api.reserve(User.U2000, Data.E2));
        CompletableFuture<Answer> second = Timeline.meanwhile(() -> api.reserve(User.U3000, Data.E2));

        List<Answer> answers = Stream.of(first.join(), second.join()).sorted((a, b) -> a.status() - b.status()).toList();

        answers.get(0).assertSuccess();
        answers.get(1).assertError(400, 20010);
        assertEquals(answers.get(0).transactionId(), DATA.soldTo(Data.E2));
        invariants.assertAnswers(answers.toArray(Answer[]::new));
        invariants.assertAll();
    }

    @Test
    void s13DoubleClickShouldBeStoppedByThePurchaseLock() {
        CompletableFuture<Answer> first;
        Answer second;
        try (CardPause slowPayment = new CardPause("C0002")) {
            first = Timeline.meanwhile(() -> api.reserve(User.U2000, Data.E2));
            awaitPaymentLock("C0002");
            second = api.reserve(User.U2000, Data.E2);
        }

        second.assertError(409, 20012);
        assertNull(second.transactionId());
        assertEquals(List.of(first.join().assertSuccess().transactionId()), DATA.transactions(2000));
        invariants.assertAll();
    }

    @Test
    void s15TokenExpiringDuringThePurchaseShouldRejectThePaymentAndReleaseTheSeat() {
        Landscape.PARTNER_FAULTS.answerLate("POST", "/hold/.*", Timing.SLOWER);
        CompletableFuture<Answer> request = Timeline.meanwhile(() -> api.reserve(User.U2000, Data.E2));
        // NOTE: T-31: the stored row shows that the token check passed; the token expires while the hold is slow
        Waits.until("the accepted request", SETTLE, () -> !DATA.transactions(2000).isEmpty());
        DATA.expireToken(2000);

        Answer answer = request.join().assertError(401, 10051);

        assertCancelled(answer.transactionId(), "payment rejected 10051");
        DATA.assertBalance("C0002", 2000);
        invariants.assertAnswers(answer);
        invariants.assertAll();
    }

    @Test
    void s16StartedEventShouldBeRejectedBeforeAnythingIsStored() {
        Answer answer = api.reserve(User.U2000, Data.E1).assertError(400, 20011);

        assertNull(answer.transactionId());
        assertEquals(List.of(), DATA.transactions(2000));
        invariants.assertAll();
    }

    @Test
    void s19SeatSoldBetweenPreCheckAndHoldShouldFailTheReservation() {
        // NOTE: T-31: the other reseller has at least 1.5 s to sell the seat while the pre-check waits for the partner
        Landscape.PARTNER_FAULTS.answerLate("GET", "/getEvent/.*", Timing.SLOWER);
        CompletableFuture<Answer> request = Timeline.meanwhile(() -> api.reserve(User.U3000, Data.E2));
        Waits.pause(Timing.SLOW.dividedBy(2));
        api.otherReseller("hold", Data.E2, "tx-other");
        api.otherReseller("confirm", Data.E2, "tx-other");

        Answer answer = request.join().assertError(400, 20010);

        assertEquals(List.of("->PENDING|request accepted", "PENDING>FAILED|hold rejected 90010"),
                     DATA.history(answer.transactionId()));
        assertEquals("tx-other", DATA.soldTo(Data.E2));
        assertEquals("none", DATA.payment(answer.transactionId()));
        invariants.assertAnswers(answer);
        invariants.assertAll();
    }

    @Test
    void s27AnotherResellerWithTheSameTransactionIdShouldNeitherCancelNorBuy() {
        CompletableFuture<Answer> request;
        Answer cancel;
        Answer confirm;
        try (CardPause slowPayment = new CardPause("C0002")) {
            request = Timeline.meanwhile(() -> api.reserve(User.U2000, Data.E2));
            awaitPaymentLock("C0002");
            cancel = api.otherReseller("cancel", Data.E2, DATA.heldBy(Data.E2));
            confirm = api.otherReseller("confirm", Data.E2, DATA.heldBy(Data.E2));
        }

        String transactionId = request.join().assertSuccess().transactionId();
        assertEquals(List.of(200, "NOTHING_TO_CANCEL"), List.of(cancel.status(), cancel.text("status")));
        confirm.assertError(422, 90010);
        assertEquals(List.of("HOLD|TICKET-API|" + transactionId, "CONFIRM_REJECTED|OTHER-RESELLER|" + transactionId,
                             "CONFIRM|TICKET-API|" + transactionId), DATA.seatHistory(Data.E2));
        invariants.assertAll();
    }
}
