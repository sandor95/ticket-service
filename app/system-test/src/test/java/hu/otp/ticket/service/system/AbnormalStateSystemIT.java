package hu.otp.ticket.service.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

// NOTE: scenarios that start from a given state instead of a request: S18, S29
class AbnormalStateSystemIT extends SystemTestSupport {

    private static final String TRANSACTION = "tx-2000";

    // NOTE: the order of the confirm and the expiry job is not controlled end to end; P2 checks both orders
    @Test
    void s18ExpiryJobAndConfirmAtTheSameMomentShouldSellTheSeatInEitherOrder() {
        paidReservationWhoseHoldExpiresNow();

        awaitStatus(TRANSACTION, "CONFIRMED");

        assertEquals(TRANSACTION, DATA.soldTo(Data.E2));
        assertTrue(Set.of(List.of("CONFIRM|TICKET-API|" + TRANSACTION),
                          List.of("EXPIRE|EXPIRY_JOB|" + TRANSACTION, "CONFIRM|TICKET-API|" + TRANSACTION))
                      .contains(DATA.seatHistory(Data.E2)), DATA.seatHistory(Data.E2)::toString);
        assertEquals("PAID", DATA.payment(TRANSACTION));
        invariants.assertAll();
    }

    // NOTE: data changed by hand is outside I4, I5 and I10; the row stays and every round reports the refused cancel
    @Test
    void s29SeatSoldByHandToCancelledPurchaseShouldBeReportedInEveryRound() {
        Timeline timeline = new Timeline();
        cancellingReservationWhoseSeatWasSoldByHand();

        timeline.at(15);

        assertEquals("CANCELLING", DATA.status("tx-1000"));
        // NOTE: an attempt touches UPDATED_AT, so the row is due again after RECONCILER_MIN_AGE (5 s here)
        assertTrue(DATA.attempts("tx-1000") >= 2, () -> "attempts " + DATA.attempts("tx-1000"));
        assertTrue(DATA.journal("ERROR").size() >= 2, () -> "errors " + DATA.journal("ERROR"));
        assertEquals("tx-1000", DATA.soldTo(Data.E2));
        assertEquals("REJECTED", DATA.payment("tx-1000"));
        invariants.assertBalances();
    }

    // NOTE: T-31: the reservation row, which the reconciler picks up, is written last, so the reconciler never sees it
    // before the hold, the payment and the history exist
    private void paidReservationWhoseHoldExpiresNow() {
        DATA.insertPayment(TRANSACTION, User.U2000, "PAID", null);
        DATA.core.update("UPDATE BANK_CARD SET AMOUNT = 0 WHERE CARD_ID = 'C0002'");
        DATA.insertTransition(TRANSACTION, User.U2000, "->PENDING", "request accepted");
        DATA.insertTransition(TRANSACTION, User.U2000, "PENDING>HELD", "seat held");
        DATA.insertTransition(TRANSACTION, User.U2000, "HELD>PAID", "payment accepted");
        DATA.partner.update("UPDATE TICKET SET HOLD_CALLER = 'TICKET-API', HOLD_TX_ID = ?, HOLD_EXPIRES_AT = NOW(3) + INTERVAL 1 "
                            + "SECOND WHERE EVENT_ID = 2 AND SEAT_ID = 1", TRANSACTION);
        DATA.insertReservation(TRANSACTION, User.U2000, "PAID", 6);
        DATA.ticket.update("UPDATE RESERVATION SET UPDATED_AT = NOW(3) - INTERVAL ? SECOND", Timing.MIN_AGE.toSeconds() - 1);
    }

    private void cancellingReservationWhoseSeatWasSoldByHand() {
        DATA.insertReservation("tx-1000", User.U1000, "CANCELLING", 0);
        DATA.insertTransition("tx-1000", User.U1000, "->PENDING", "request accepted");
        DATA.insertTransition("tx-1000", User.U1000, "PENDING>HELD", "seat held");
        DATA.insertTransition("tx-1000", User.U1000, "HELD>CANCELLING", "payment rejected 10101");
        DATA.insertPayment("tx-1000", User.U1000, "REJECTED", 10101);
        DATA.partner.update("UPDATE TICKET SET SOLD_CALLER = 'TICKET-API', SOLD_TX_ID = 'tx-1000', RESERVATION_ID = 777 "
                            + "WHERE EVENT_ID = 2 AND SEAT_ID = 1");
    }
}
