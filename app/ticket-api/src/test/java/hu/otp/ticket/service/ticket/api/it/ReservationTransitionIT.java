package hu.otp.ticket.service.ticket.api.it;

import static hu.otp.ticket.service.ticket.api.model.ReservationStatus.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.model.ReservationStatus;
import hu.otp.ticket.service.ticket.api.persistentlayer.ReservationRepository;
import hu.otp.ticket.service.ticket.api.persistentlayer.UniqueKeys;
import hu.otp.ticket.service.ticket.api.reservation.ReservationReasons;
import hu.otp.ticket.service.ticket.api.reservation.ReservationTransitionService;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationConflictException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

class ReservationTransitionIT extends IntegrationTestSupport {

    private static final long EVENT_ID = 4242L;

    private static final AtomicInteger SEATS = new AtomicInteger();

    private static final Instant HOLD_EXPIRES_AT = Instant.parse("2026-12-03T10:30:00.123Z");

    private static final String HELD_REASON = ReservationReasons.seatHeldUntil(HOLD_EXPIRES_AT);

    @Autowired
    private ReservationTransitionService transitions;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // NOTE: every transition of plan section 10.4 with each of its reasons of section 3.4;
    // the path leads to the source status of the last step
    static Stream<Arguments> plannedTransitions() {
        return Stream.of(
                Arguments.of(List.of(), HELD, HELD_REASON),
                Arguments.of(List.of(), FAILED, ReservationReasons.holdRejected(90010)),
                Arguments.of(List.of(), CANCELLING, ReservationReasons.HOLD_OUTCOME_UNKNOWN),
                Arguments.of(List.of(HELD), PAID, ReservationReasons.PAYMENT_ACCEPTED),
                Arguments.of(List.of(HELD), PAID, ReservationReasons.PAYMENT_FOUND_PAID),
                Arguments.of(List.of(HELD), CANCELLING, ReservationReasons.paymentRejected(10101)),
                Arguments.of(List.of(HELD), CANCELLING, ReservationReasons.PAYMENT_VOIDED),
                Arguments.of(List.of(HELD, PAID), CONFIRMED, ReservationReasons.saleConfirmed(123L)),
                Arguments.of(List.of(HELD, PAID), REFUND_PENDING, ReservationReasons.confirmRejected(90090)),
                Arguments.of(List.of(HELD, CANCELLING), CANCELLED, ReservationReasons.SEAT_RELEASED),
                Arguments.of(List.of(CANCELLING), CANCELLED, ReservationReasons.NOTHING_TO_RELEASE),
                Arguments.of(List.of(HELD, PAID, REFUND_PENDING), REFUNDED, ReservationReasons.PAYMENT_REFUNDED));
    }

    @ParameterizedTest(name = "{1} after {0}: {2}")
    @MethodSource("plannedTransitions")
    void shouldWriteOneHistoryRowWithTheReasonForEveryPlannedTransition(List<ReservationStatus> path,
                                                                         ReservationStatus target, String reason) {
        // given
        Reservation reservation = acceptedReservation();
        walk(reservation, path);
        ReservationStatus source = reservation.getStatus();

        // when
        transitions.move(reservation, target, reason);

        // then
        List<String> history = history(reservation.getTransactionId());
        assertEquals(path.size() + 2, history.size());
        assertEquals(source + "|" + target + "|" + reason, history.getLast());
        if (target.deletesReservation()) {
            assertFalse(rowExists(reservation.getTransactionId()), "a terminal failure deletes the row");
        } else {
            assertEquals(target + "|" + (path.size() + 1), statusAndVersion(reservation.getTransactionId()));
        }
    }

    @Test
    void shouldStoreTheHoldExpiryAndThePartnerReservationIdWithTheirStatus() {
        // given
        Reservation reservation = acceptedReservation();
        backdateTimes(reservation.getTransactionId());

        // when
        reservation.setHoldExpiresAt(HOLD_EXPIRES_AT);
        transitions.move(reservation, HELD, HELD_REASON);
        transitions.move(reservation, PAID, ReservationReasons.PAYMENT_ACCEPTED);
        reservation.setPartnerReservationId(123L);
        transitions.move(reservation, CONFIRMED, ReservationReasons.saleConfirmed(123L));

        // then
        Reservation stored = reservationRepository.findById(reservation.getId()).orElseThrow();
        assertEquals(HOLD_EXPIRES_AT, stored.getHoldExpiresAt());
        assertEquals(123L, stored.getPartnerReservationId());
        assertTrue(jdbcTemplate.queryForObject("SELECT UPDATED_AT > NOW(3) - INTERVAL 30 SECOND FROM RESERVATION "
                                               + "WHERE TRANSACTION_ID = ?", Boolean.class, reservation.getTransactionId()),
                   "every status change sets UPDATED_AT from the database clock");
    }

    @Test
    void shouldRefuseTransitionsThePlanDoesNotAllowAndChangeNothing() {
        // given
        Reservation reservation = acceptedReservation();

        // when, then
        assertThrows(IllegalStateException.class, () -> transitions.move(reservation, PAID, ReservationReasons.PAYMENT_ACCEPTED));
        assertEquals("PENDING|0", statusAndVersion(reservation.getTransactionId()));
        assertEquals(1, history(reservation.getTransactionId()).size());
    }

    @Test
    void shouldStopTheSlowerWriterThatReadAnOlderVersion() {
        // given
        Reservation reservation = acceptedReservation();
        Reservation staleCopy = copy(reservation);
        transitions.move(reservation, HELD, HELD_REASON);

        // when, then
        assertThrows(ReservationConflictException.class,
                     () -> transitions.move(staleCopy, CANCELLING, ReservationReasons.HOLD_OUTCOME_UNKNOWN));
        assertEquals("HELD|1", statusAndVersion(reservation.getTransactionId()));
        assertEquals(List.of("null|PENDING|request accepted", "PENDING|HELD|" + HELD_REASON),
                     history(reservation.getTransactionId()));
    }

    @Test
    void shouldLetOnlyOneOfTwoParallelWritersMoveTheRowFromTheSameVersion() throws InterruptedException {
        // given
        Reservation reservation = acceptedReservation();
        walk(reservation, List.of(HELD));
        AtomicInteger conflicts = new AtomicInteger();

        // when
        Thread payer = Thread.ofPlatform().start(() -> moveCountingConflict(copy(reservation), PAID, conflicts));
        Thread canceller = Thread.ofPlatform().start(() -> moveCountingConflict(copy(reservation), CANCELLING, conflicts));
        payer.join();
        canceller.join();

        // then
        assertEquals(1, conflicts.get());
        List<String> history = history(reservation.getTransactionId());
        assertEquals(3, history.size());
        assertEquals(1, history.stream().filter(row -> row.startsWith("HELD|")).count());
        assertTrue(statusAndVersion(reservation.getTransactionId()).endsWith("|2"));
    }

    @Test
    void shouldNotLetDirtyManagedEntityOverwriteTheChangeOfAnotherWriter() {
        // given
        Reservation reservation = acceptedReservation();

        // when
        Boolean conflict = transactionTemplate.execute(status -> {
            status.setRollbackOnly();
            Reservation managed = reservationRepository.findById(reservation.getId()).orElseThrow();
            moveInOtherTransaction(copy(reservation), CANCELLING);
            managed.setHoldExpiresAt(HOLD_EXPIRES_AT);
            return moveCountingConflict(managed, HELD, new AtomicInteger());
        });

        // then
        assertTrue(conflict);
        assertEquals("CANCELLING|1", statusAndVersion(reservation.getTransactionId()));
        assertEquals(2, history(reservation.getTransactionId()).size());
    }

    @Test
    void shouldFreeTheSeatKeyWhenTheReservationEndsInFailure() {
        // given
        Reservation failed = acceptedReservation();
        transitions.move(failed, FAILED, ReservationReasons.holdRejected(90010));

        // when
        Reservation next = transitions.accept(newReservation(failed.getSeatCode()));

        // then
        assertEquals("PENDING|0", statusAndVersion(next.getTransactionId()));
    }

    @Test
    void shouldKeepTheSeatKeyOfConfirmedReservation() {
        // given
        Reservation confirmed = acceptedReservation();
        walk(confirmed, List.of(HELD, PAID, CONFIRMED));

        // when, then
        assertThrows(DataIntegrityViolationException.class, () -> transitions.accept(newReservation(confirmed.getSeatCode())));
        assertEquals(4, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM RESERVATION_HISTORY WHERE EVENT_ID = ? "
                                                    + "AND SEAT_CODE = ?", Integer.class, EVENT_ID, confirmed.getSeatCode()),
                     "the refused insert leaves no history row");
    }

    // NOTE: T-18: only the seat key violation of the insert is read as a repeated request
    @Test
    void shouldTellTheSeatKeyViolationApartFromAnyOtherViolation() {
        // given
        Reservation pending = acceptedReservation();

        // when
        DataIntegrityViolationException duplicate = assertThrows(DataIntegrityViolationException.class,
                                                                 () -> transitions.accept(newReservation(pending.getSeatCode())));
        DataIntegrityViolationException tooLong = assertThrows(DataIntegrityViolationException.class,
                                                               () -> transitions.accept(newReservation("SEAT-CODE-TOO-LONG")));

        // then
        assertEquals(List.of(true, false), List.of(UniqueKeys.isViolated(duplicate, UniqueKeys.EVENT_SEAT),
                                                   UniqueKeys.isViolated(tooLong, UniqueKeys.EVENT_SEAT)));
    }

    private void moveInOtherTransaction(Reservation reservation, ReservationStatus target) {
        Thread writer = Thread.ofPlatform().start(() -> transitions.move(reservation, target, "other writer"));
        try {
            writer.join();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    private boolean moveCountingConflict(Reservation reservation, ReservationStatus target, AtomicInteger conflicts) {
        try {
            transitions.move(reservation, target, "parallel " + target);
            return false;
        } catch (ReservationConflictException ex) {
            conflicts.incrementAndGet();
            return true;
        }
    }

    private void walk(Reservation reservation, List<ReservationStatus> path) {
        for (ReservationStatus status : path) {
            transitions.move(reservation, status, "step " + status);
        }
    }

    private Reservation acceptedReservation() {
        return transitions.accept(newReservation(nextSeat()));
    }

    private void backdateTimes(String transactionId) {
        jdbcTemplate.update("UPDATE RESERVATION SET CREATED_AT = CREATED_AT - INTERVAL 1 MINUTE, "
                            + "UPDATED_AT = UPDATED_AT - INTERVAL 1 MINUTE WHERE TRANSACTION_ID = ?", transactionId);
    }

    private static Reservation copy(Reservation reservation) {
        Reservation copy = reservation.toBuilder().build();
        copy.setId(reservation.getId());
        return copy;
    }

    private static Reservation newReservation(String seatCode) {
        return Reservation.builder()
                          .transactionId(UUID.randomUUID().toString())
                          .eventId(EVENT_ID)
                          .seatCode(seatCode)
                          .userId(1000L)
                          .cardId("C0001")
                          .amount(new BigDecimal("1500"))
                          .currency("HUF")
                          .build();
    }

    private static String nextSeat() {
        return "T" + SEATS.incrementAndGet();
    }

    private boolean rowExists(String transactionId) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM RESERVATION WHERE TRANSACTION_ID = ?", Integer.class,
                                           transactionId) == 1;
    }

    private String statusAndVersion(String transactionId) {
        return jdbcTemplate.queryForObject("SELECT CONCAT(STATUS, '|', VERSION) FROM RESERVATION WHERE TRANSACTION_ID = ?",
                                           String.class, transactionId);
    }

    private List<String> history(String transactionId) {
        return jdbcTemplate.queryForList("SELECT CONCAT(COALESCE(FROM_STATUS, 'null'), '|', TO_STATUS, '|', REASON) "
                                         + "FROM RESERVATION_HISTORY WHERE TRANSACTION_ID = ? ORDER BY ID",
                                         String.class, transactionId);
    }
}
