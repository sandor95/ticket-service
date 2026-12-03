package hu.otp.ticket.service.ticket.api.it;

import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.model.ReservationStatus;
import hu.otp.ticket.service.ticket.api.persistentlayer.ReservationRepository;
import hu.otp.ticket.service.ticket.api.reservation.ReservationTransitionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

// NOTE: request parts of the scenarios of V3b (phases.md P3b); the reconciler parts follow in P3c
class ReservationFlowIT extends StubbedRemoteSupport {

    private static final String PAY = "/pay";

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private ReservationTransitionService transitions;

    @Test
    void s1ShouldHoldPayConfirmAndAnswerTheSale() throws Exception {
        // given
        stubPurchase(8001L);

        // when
        Answer answer = reserve(8001L, 2000L, "C0002");

        // then
        assertEquals(200, answer.status());
        assertTrue(answer.body().path("success").asBoolean());
        assertEquals("Event 8001", answer.body().path("eventName").asString());
        assertEquals("CONFIRMED", status(answer.transactionId()));
        assertEquals(List.of("null|PENDING", "PENDING|HELD", "HELD|PAID", "PAID|CONFIRMED"),
                     transitions(answer.transactionId()));
        assertEquals(0, locks(8001L));
        REMOTE.verify(postRequestedFor(urlEqualTo(PAY)).withRequestBody(containing(answer.transactionId())));
    }

    @ParameterizedTest
    @CsvSource({"8002, 400, 10101", "8003, 400, 10100", "8004, 401, 10051", "8005, 409, 10110"})
    void s2s3s15s22ShouldCancelTheHoldAndAnswerThePaymentRejection(long eventId, int status, int code) throws Exception {
        // given
        stubPurchase(eventId);
        stubPay(error(status, code));

        // when
        Answer answer = reserve(eventId, 2000L, "C0002");

        // then
        assertEquals(List.of(status, code), List.of(answer.status(), answer.errorCode()));
        assertNull(status(answer.transactionId()), "the cancelled row is deleted");
        assertEquals("CANCELLING|CANCELLED|seat released", history(answer.transactionId()).getLast());
        REMOTE.verify(postRequestedFor(urlEqualTo("/cancel/event/" + eventId + "/seat/" + SEAT))
                              .withRequestBody(containing("payment rejected " + code)));
        assertEquals(0, calls("/confirm/event/" + eventId + "/seat/" + SEAT));
        assertEquals(0, locks(eventId));
    }

    @Test
    void s5ShouldAnswerSeatReservedWithoutTransactionIdToTheSecondBuyer() throws Exception {
        // given
        stubPurchase(8006L);
        Answer first = reserve(8006L, 2000L, "C0002");

        // when
        Answer second = reserve(8006L, 3000L, "C0003");

        // then
        assertEquals(200, first.status());
        assertEquals(List.of(400, 20010), List.of(second.status(), second.errorCode()));
        assertNull(second.transactionId());
        assertEquals(1, calls("/hold/event/8006/seat/" + SEAT));
        assertEquals(1, calls(PAY));
    }

    @Test
    void s13ShouldStopTheDoubleClickAtThePurchaseLock() throws Exception {
        // given
        stubPurchase(8007L);
        stubPay(okJson("{\"success\":true}").withFixedDelay(1500));
        AtomicReference<Answer> first = new AtomicReference<>();
        Thread click = Thread.ofPlatform().start(() -> first.set(reserveQuietly(8007L)));
        awaitCall(PAY);

        // when
        Answer second = reserve(8007L, 2000L, "C0002");
        click.join();

        // then
        assertEquals(List.of(409, 20012), List.of(second.status(), second.errorCode()));
        assertNull(second.transactionId());
        assertEquals(200, first.get().status());
        assertEquals(1, calls(PAY));
    }

    @Test
    void s14ShouldKeepThePendingRowAndAnswerPartnerNotAvailableWhenTheHoldAnswerIsLost() throws Exception {
        // given
        stubPurchase(8008L);
        stubSeat("hold", 8008L, held().withFixedDelay((int) PARTNER_READ_TIMEOUT.multipliedBy(2).toMillis()));

        // when
        Answer answer = reserve(8008L, 2000L, "C0002");

        // then
        assertEquals(List.of(503, 20404), List.of(answer.status(), answer.errorCode()));
        assertEquals("PENDING", status(answer.transactionId()), "the reconciler releases it");
        assertEquals(0, calls(PAY));
        assertEquals(0, locks(8008L));
    }

    @Test
    void s16ShouldRejectStartedEventBeforeStoringAnything() throws Exception {
        // given
        stubPurchase(8009L);
        stubEvent(8009L, Instant.now().minus(Duration.ofDays(30)));

        // when
        Answer answer = reserve(8009L, 2000L, "C0002");

        // then
        assertEquals(List.of(400, 20011), List.of(answer.status(), answer.errorCode()));
        assertNull(answer.transactionId());
        assertEquals(0, rows(8009L));
        assertEquals(0, calls("/hold/event/8009/seat/" + SEAT));
    }

    @Test
    void s19ShouldDeleteTheRowAndAnswerSeatReservedWhenTheHoldIsRejected() throws Exception {
        // given
        stubPurchase(8010L);
        stubSeat("hold", 8010L, error(422, 90010));

        // when
        Answer answer = reserve(8010L, 3000L, "C0003");

        // then
        assertEquals(List.of(400, 20010), List.of(answer.status(), answer.errorCode()));
        assertEquals(List.of("null|PENDING|request accepted", "PENDING|FAILED|hold rejected 90010"),
                     history(answer.transactionId()));
        assertEquals(0, rows(8010L));
        assertEquals(0, calls(PAY));
    }

    @Test
    void s20ShouldAnswerPendingUntilTheEarlierPurchaseIsConfirmed() throws Exception {
        // given
        stubPurchase(8011L);
        stubPay(okJson("{\"success\":true}").withFixedDelay((int) CORE_READ_TIMEOUT.multipliedBy(2).toMillis()));
        Answer first = reserve(8011L, 2000L, "C0002");

        // when
        Answer repeat = reserve(8011L, 2000L, "C0002");
        settle(8011L, List.of(ReservationStatus.PAID, ReservationStatus.CONFIRMED));
        Answer afterSettling = reserve(8011L, 2000L, "C0002");

        // then
        assertEquals(List.of(202, 20999), List.of(first.status(), first.errorCode()));
        assertEquals(List.of(202, 20999), List.of(repeat.status(), repeat.errorCode()));
        assertEquals(first.transactionId(), repeat.transactionId());
        assertEquals(200, afterSettling.status());
        assertEquals(first.transactionId(), afterSettling.transactionId());
        assertEquals("Event 8011", afterSettling.body().path("eventName").asString());
        assertEquals(1, calls(PAY));
    }

    @Test
    void s21ShouldAnswerPurchaseInProgressWithTheEarlierTransactionWhileItIsPending() throws Exception {
        // given
        stubPurchase(8012L);
        stubSeat("hold", 8012L, held().withFixedDelay((int) PARTNER_READ_TIMEOUT.multipliedBy(2).toMillis()));
        Answer first = reserve(8012L, 2000L, "C0002");

        // when
        Answer repeat = reserve(8012L, 2000L, "C0002");

        // then
        assertEquals(List.of(503, 20404), List.of(first.status(), first.errorCode()));
        assertEquals(List.of(409, 20012), List.of(repeat.status(), repeat.errorCode()));
        assertEquals(first.transactionId(), repeat.transactionId());
        assertEquals(1, calls("/hold/event/8012/seat/" + SEAT));
    }

    @Test
    void i7ShouldCommitTheHeldRowBeforeThePaymentCall() throws Exception {
        // given
        stubPurchase(8013L);
        stubPay(okJson("{\"success\":true}").withFixedDelay(1500));
        Thread purchase = Thread.ofPlatform().start(() -> reserveQuietly(8013L));
        awaitCall(PAY);

        // when: another connection reads and locks the rows while /pay is open
        String held = jdbcTemplate.queryForObject("SELECT STATUS FROM RESERVATION WHERE EVENT_ID = ? FOR UPDATE NOWAIT",
                                                  String.class, 8013L);
        Integer lock = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM RESERVATION_LOCK WHERE EVENT_ID = ? FOR UPDATE NOWAIT",
                                                   Integer.class, 8013L);
        purchase.join();

        // then
        assertEquals("HELD", held, "no transaction spans the remote call");
        assertEquals(1, lock);
        assertEquals(0, locks(8013L));
    }

    private Answer reserveQuietly(long eventId) {
        try {
            return reserve(eventId, 2000L, "C0002");
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private void settle(long eventId, List<ReservationStatus> path) {
        Reservation reservation = reservationRepository.findByEventIdAndSeatCode(eventId, SEAT).orElseThrow();
        for (ReservationStatus target : path) {
            transitions.move(reservation, target, "settled in test");
        }
    }

    private List<String> transitions(String transactionId) {
        return history(transactionId).stream().map(row -> row.substring(0, row.lastIndexOf('|'))).toList();
    }

    private int rows(long eventId) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM RESERVATION WHERE EVENT_ID = ?", Integer.class, eventId);
    }
}
