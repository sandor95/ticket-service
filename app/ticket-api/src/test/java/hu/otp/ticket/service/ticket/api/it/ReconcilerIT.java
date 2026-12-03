package hu.otp.ticket.service.ticket.api.it;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.JournalType;
import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.persistentlayer.ReservationRepository;
import hu.otp.ticket.service.ticket.api.reconciler.Reconciler;
import hu.otp.ticket.service.ticket.api.reservation.ReservationReasons;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

// NOTE: plan section 5; the tests run the rounds themselves and age the rows instead of waiting for RECONCILER_MIN_AGE
class ReconcilerIT extends ReconcilerSupport {

    @Autowired
    private Reconciler reconciler;

    @Autowired
    private ReservationRepository reservationRepository;

    @MockitoSpyBean
    private JournalService journalService;

    @BeforeEach
    void forgetJournal() {
        clearInvocations(journalService);
    }

    @Test
    void s6s20ShouldConfirmThePaidPaymentWhoseAnswerWasLostAndAnswerTheRepeatWithTheSale() throws Exception {
        // given
        stubPurchase(8101L);
        stubPay(okJson("{\"success\":true}").withFixedDelay((int) CORE_READ_TIMEOUT.multipliedBy(2).toMillis()));
        Answer first = reserve(8101L, 2000L, "C0002");
        stubPaymentStatus("PAID");

        // when
        int handled = roundAfterMinAge(first.transactionId());
        Answer repeat = reserve(8101L, 2000L, "C0002");

        // then
        assertEquals(List.of(202, 1), List.of(first.status(), handled));
        assertEquals(List.of("HELD|PAID|payment found paid", "PAID|CONFIRMED|" + ReservationReasons.saleConfirmed(8101L)),
                     lastTransitions(first.transactionId(), 2));
        assertEquals(List.of(200, first.transactionId()), List.of(repeat.status(), repeat.transactionId()));
        assertEquals(1, calls("/confirm/event/8101/seat/" + SEAT));
        verify(journalService).save(argThat(journal -> journal.getType() == JournalType.RECONCILIATION
                                                       && journal.getContent().endsWith("PAID to CONFIRMED by the reconciler")));
        assertNothingOpen();
    }

    @Test
    void s7ShouldVoidTheLostPaymentAndReleaseTheSeat() throws Exception {
        // given
        stubPurchase(8102L);
        stubPay(okJson("{\"success\":true}").withFixedDelay((int) CORE_READ_TIMEOUT.multipliedBy(2).toMillis()));
        String transactionId = reserve(8102L, 2000L, "C0002").transactionId();
        stubPaymentStatus("NOT_FOUND");
        stubVoid(okJson("{\"status\":\"VOIDED\"}"));

        // when
        roundAfterMinAge(transactionId);

        // then
        assertEquals(List.of("HELD|CANCELLING|payment voided", "CANCELLING|CANCELLED|seat released"),
                     lastTransitions(transactionId, 2));
        assertEquals(1, coreCalls(VOID));
        assertNull(status(transactionId));
        assertNothingOpen();
    }

    @Test
    void s8ShouldReleaseTheStaleLockAndCancelTheHoldWithoutPayment() {
        // given
        String transactionId = insertRow(8103L, "HELD", 0);
        insertLock(8103L, transactionId);
        stubSeat("cancel", 8103L, okJson("{\"status\":\"FREE\"}"));
        stubPaymentStatus("NOT_FOUND");
        stubVoid(okJson("{\"status\":\"VOIDED\"}"));

        // when
        reconciler.runRound();

        // then
        assertEquals(List.of("HELD|CANCELLING|payment voided", "CANCELLING|CANCELLED|seat released"),
                     lastTransitions(transactionId, 2));
        assertEquals(0, locks(8103L));
        assertNothingOpen();
    }

    @Test
    void s9ShouldConfirmTheHeldRowWhosePaymentIsPaid() {
        // given
        String transactionId = insertRow(8104L, "HELD", 0);
        stubPaymentStatus("PAID");
        stubSeat("confirm", 8104L, okJson("{\"status\":\"SOLD\",\"reservationId\":8104}"));

        // when
        reconciler.runRound();

        // then
        assertEquals("CONFIRMED", status(transactionId));
        assertEquals(List.of("HELD|PAID|payment found paid", "PAID|CONFIRMED|" + ReservationReasons.saleConfirmed(8104L)),
                     lastTransitions(transactionId, 2));
        assertNothingOpen();
    }

    @ParameterizedTest
    @ValueSource(ints = {90010, 90090})
    void s10s26ShouldRefundWhenThePartnerRefusesTheConfirm(int partnerCode) {
        // given
        long eventId = 8100L + partnerCode % 1000;
        String transactionId = insertRow(eventId, "PAID", 0);
        stubSeat("confirm", eventId, error(422, partnerCode));
        stubRefund(okJson("{\"status\":\"REFUNDED\"}"));

        // when
        reconciler.runRound();

        // then
        assertEquals(List.of("PAID|REFUND_PENDING|" + ReservationReasons.confirmRejected(partnerCode),
                             "REFUND_PENDING|REFUNDED|payment refunded"), lastTransitions(transactionId, 2));
        assertEquals(1, coreCalls(REFUND));
        assertNothingOpen();
    }

    @Test
    void s11ShouldKeepThePaidRowWhileThePartnerIsDownAndConfirmItLater() {
        // given
        String transactionId = insertRow(8105L, "PAID", 0);
        stubSeat("confirm", 8105L, aResponse().withStatus(503));

        // when
        reconciler.runRound();
        String whileDown = status(transactionId);
        stubSeat("confirm", 8105L, okJson("{\"status\":\"SOLD\",\"reservationId\":8105}"));
        int handledAtOnce = reconciler.runRound();
        roundAfterMinAge(transactionId);

        // then
        assertEquals(List.of("PAID", 0), List.of(whileDown, handledAtOnce));
        assertEquals("CONFIRMED", status(transactionId));
        assertEquals(2, attempts(transactionId));
        assertNothingOpen();
    }

    @Test
    void s12ShouldFinishTheCancelWithThePaymentRejectionReasonWhenThePartnerIsBack() throws Exception {
        // given
        stubPurchase(8106L);
        stubPay(error(400, 10101));
        stubSeat("cancel", 8106L, aResponse().withStatus(503));
        String transactionId = reserve(8106L, 1000L, "C0001").transactionId();

        // when
        roundAfterMinAge(transactionId);
        String whileDown = status(transactionId);
        stubSeat("cancel", 8106L, okJson("{\"status\":\"NOTHING_TO_CANCEL\"}"));
        roundAfterMinAge(transactionId);

        // then
        assertEquals("CANCELLING", whileDown);
        assertEquals(List.of("HELD|CANCELLING|payment rejected 10101", "CANCELLING|CANCELLED|nothing to release"),
                     lastTransitions(transactionId, 2));
        assertEquals(3, cancelCalls(8106L, "payment rejected 10101"));
        assertNothingOpen();
    }

    @Test
    void s17ShouldRetryTheFailedRefund() {
        // given
        String transactionId = insertRow(8107L, "PAID", 0);
        stubSeat("confirm", 8107L, error(422, 90010));
        stubRefund(aResponse().withStatus(503));

        // when
        reconciler.runRound();
        String whileDown = status(transactionId);
        stubRefund(okJson("{\"status\":\"REFUNDED\"}"));
        roundAfterMinAge(transactionId);

        // then
        assertEquals("REFUND_PENDING", whileDown);
        assertEquals("REFUND_PENDING|REFUNDED|payment refunded", lastTransitions(transactionId, 1).getFirst());
        assertEquals(2, coreCalls(REFUND));
        assertEquals(1, calls("/confirm/event/8107/seat/" + SEAT));
        assertNothingOpen();
    }

    @Test
    void s21ShouldReleaseThePendingRowSoTheRepeatBuysAnew() throws Exception {
        // given
        stubPurchase(8108L);
        stubSeat("hold", 8108L, held().withFixedDelay((int) PARTNER_READ_TIMEOUT.multipliedBy(2).toMillis()));
        Answer first = reserve(8108L, 2000L, "C0002");

        // when
        roundAfterMinAge(first.transactionId());
        stubSeat("hold", 8108L, held());
        Answer repeat = reserve(8108L, 2000L, "C0002");

        // then
        assertEquals(List.of(503, 20404), List.of(first.status(), first.errorCode()));
        assertEquals(List.of("PENDING|CANCELLING|hold outcome unknown", "CANCELLING|CANCELLED|seat released"),
                     lastTransitions(first.transactionId(), 2));
        assertEquals(200, repeat.status());
        assertNotEquals(first.transactionId(), repeat.transactionId());
        assertNothingOpen();
    }

    @Test
    void s29ShouldReportTheRefusedCancelInEveryRoundAndKeepTheRow() {
        // given
        String transactionId = insertRow(8109L, "CANCELLING", 0);
        insertHistory(8109L, transactionId, "payment rejected 10101");
        stubSeat("cancel", 8109L, error(409, 90011));

        // when
        reconciler.runRound();
        roundAfterMinAge(transactionId);

        // then
        assertEquals("CANCELLING", status(transactionId));
        assertEquals(2, cancelCalls(8109L, "payment rejected 10101"));
        verify(journalService, times(2)).save(argThat(journal -> journal.getType() == JournalType.ERROR
                                                                 && journal.getContent().contains("(90011)")));
    }

    @Test
    void shouldAlertWhenTheRowReachesTheAttemptThreshold() {
        // given
        String transactionId = insertRow(8112L, "PAID", 19);
        stubSeat("confirm", 8112L, aResponse().withStatus(503));

        // when
        reconciler.runRound();

        // then
        assertEquals(List.of("PAID", 20), List.of(status(transactionId), attempts(transactionId)));
        verify(journalService).save(argThat(journal -> journal.getType() == JournalType.ERROR && journal.getContent().equals(
                "Reservation " + transactionId + " needs attention: still PAID after 20 reconciliation attempts")));
    }

    @Test
    void shouldLeaveRowsYoungerThanTheMinimumAge() {
        // given
        String transactionId = insertRow(8111L, "PAID", 0);
        jdbcTemplate.update("UPDATE RESERVATION SET UPDATED_AT = NOW(3) WHERE TRANSACTION_ID = ?", transactionId);

        // when
        int handled = reconciler.runRound();

        // then
        assertEquals(List.of(0, 0), List.of(handled, attempts(transactionId)));
        assertEquals(0, calls("/confirm/event/8111/seat/" + SEAT));
        verify(journalService, never()).save(argThat(journal -> true));
    }

    @Test
    void i12ShouldAnswerPendingWhenTheReconcilerTookTheRowOverDuringThePayment() throws Exception {
        // given
        stubPurchase(8113L);
        stubPay(okJson("{\"success\":true}").withFixedDelay(2000));
        stubPaymentStatus("PAID");

        // when
        Answer answer = reserveWhileTheReconcilerSettles(8113L);

        // then
        assertEquals(List.of(202, 20999), List.of(answer.status(), answer.errorCode()));
        assertEquals(4, history(answer.transactionId()).size());
        assertEquals(List.of("HELD|PAID|payment found paid", "PAID|CONFIRMED|" + ReservationReasons.saleConfirmed(8113L)),
                     lastTransitions(answer.transactionId(), 2));
        assertEquals(1, calls("/confirm/event/8113/seat/" + SEAT));
        assertNothingOpen();
    }

    @Test
    void i10ShouldKeepThePurchaseLockYoungerThanTheMinimumAge() {
        // given
        insertLock(8114L, "rc-8114");
        jdbcTemplate.update("UPDATE RESERVATION_LOCK SET CREATED_AT = NOW() WHERE TRANSACTION_ID = 'rc-8114'");

        // when
        reconciler.runRound();

        // then
        assertEquals(1, locks(8114L));
    }

    @Test
    void shouldSelectTheOldestDueRowsUpToTheBatchSize() {
        // given
        List<String> transactionIds = List.of(insertRow(8115L, "HELD", 0), insertRow(8116L, "PAID", 0),
                                              insertRow(8117L, "CANCELLING", 0), insertRow(8118L, "PAID", 0));
        jdbcTemplate.update("UPDATE RESERVATION SET UPDATED_AT = NOW(3) - INTERVAL 30 MINUTE WHERE EVENT_ID = 8117");
        jdbcTemplate.update("UPDATE RESERVATION SET UPDATED_AT = NOW(3) - INTERVAL 20 MINUTE WHERE EVENT_ID = 8115");
        jdbcTemplate.update("UPDATE RESERVATION SET UPDATED_AT = NOW(3) WHERE EVENT_ID = 8118");

        // when
        List<Reservation> due = reservationRepository.findDueForReconciliation(Duration.ofMinutes(3).toMillis(), 2);

        // then
        assertEquals(List.of(transactionIds.get(2), transactionIds.get(0)),
                     due.stream().map(Reservation::getTransactionId).toList());
    }

    // NOTE: the row is aged while the request waits for /pay; the purchase lock stays young, as it would in production
    private Answer reserveWhileTheReconcilerSettles(long eventId) throws Exception {
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<Answer> request = executor.submit(() -> reserve(eventId, 2000L, "C0002"));
            awaitCall("/pay");
            jdbcTemplate.update("UPDATE RESERVATION SET UPDATED_AT = NOW(3) - INTERVAL 10 MINUTE WHERE EVENT_ID = ?", eventId);
            reconciler.runRound();
            return request.get();
        }
    }

    private int roundAfterMinAge(String transactionId) {
        age(transactionId);
        return reconciler.runRound();
    }

    private int cancelCalls(long eventId, String reason) {
        return REMOTE.findAll(seatCallRequest("cancel", eventId).withRequestBody(containing(reason))).size();
    }
}
