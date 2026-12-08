package hu.otp.ticket.service.ticket.api.reservation;

import static hu.otp.ticket.service.ticket.api.model.ReservationStatus.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.stream.Stream;

import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.model.ReservationLock;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationConflictException;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationException;
import hu.otp.ticket.service.ticket.api.reservation.model.RemoteOutcome;
import hu.otp.ticket.service.ticket.api.reservation.model.ReservationDTO;
import hu.otp.ticket.service.ticket.api.reservation.remote.PaymentGateway;
import hu.otp.ticket.service.ticket.api.reservation.remote.SeatGateway;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;

@ExtendWith(MockitoExtension.class)
class ReservationServiceImplTest {

    private static final String TX = "tx-1";

    private static final String TOKEN = "token";

    private static final Instant HOLD_EXPIRES_AT = Instant.parse("2026-12-03T12:30:00Z");

    private static final ZonedDateTime START = ZonedDateTime.parse("2026-12-10T19:00:00+01:00");

    @Mock
    private SeatGateway seatGateway;

    @Mock
    private PaymentGateway paymentGateway;

    @Mock
    private ReservationLockService lockService;

    @Mock
    private ReservationTransitionService transitions;

    @Mock
    private ReservationSettlement settlement;

    @Mock
    private RepeatedRequestAnswer repeatedRequestAnswer;

    @Spy
    private ReservationMapper reservationMapper = new ReservationMapperImpl();

    @InjectMocks
    private ReservationServiceImpl reservationService;

    private final ReservationLock lock = new ReservationLock();

    @BeforeEach
    void setUp() {
        lenient().when(lockService.lock(7L, 2000L, TX)).thenReturn(lock);
        lenient().when(transitions.accept(any(Reservation.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    static Stream<Arguments> paymentRejections() {
        return Stream.of(
                Arguments.of(10051, ReservationError.TOKEN_INVALID),
                Arguments.of(10101, ReservationError.CARD_LIMIT),
                Arguments.of(10110, ReservationError.CARD_PAYMENT_IN_PROGRESS),
                Arguments.of(10105, ReservationError.UNKNOWN_ERROR));
    }

    @Test
    void shouldHoldPayAndConfirmAndReleaseTheLock() throws ReservationException {
        // given
        when(seatGateway.hold(any())).thenReturn(RemoteOutcome.success(HOLD_EXPIRES_AT));
        when(paymentGateway.pay(any(), anyString())).thenReturn(RemoteOutcome.success(true));
        when(seatGateway.confirm(any())).thenReturn(RemoteOutcome.success(123L));

        // when
        Reservation confirmed = reservationService.reserve(request());

        // then
        assertEquals(HOLD_EXPIRES_AT, confirmed.getHoldExpiresAt());
        assertEquals(123L, confirmed.getPartnerReservationId());
        InOrder order = inOrder(transitions, paymentGateway, lockService);
        order.verify(transitions).move(confirmed, HELD, "seat held until 2026-12-03T12:30:00Z");
        order.verify(paymentGateway).pay(confirmed, TOKEN);
        order.verify(transitions).move(confirmed, PAID, "payment accepted");
        order.verify(transitions).move(confirmed, CONFIRMED, "sale confirmed 123");
        order.verify(lockService).unlock(lock);
    }

    @Test
    void shouldStoreThePreCheckDataOnThePendingRow() throws ReservationException {
        // given
        when(seatGateway.hold(any())).thenReturn(RemoteOutcome.unknown());
        ArgumentCaptor<Reservation> pending = ArgumentCaptor.forClass(Reservation.class);

        // when
        assertThrows(ReservationException.class, () -> reservationService.reserve(request()));

        // then
        verify(transitions).accept(pending.capture());
        Reservation row = pending.getValue();
        assertEquals(List.of(7L, "S1", 2000L, "C0002", new BigDecimal("2000"), "HUF", "Concert", TX),
                     List.of(row.getEventId(), row.getSeatCode(), row.getUserId(), row.getCardId(),
                                       row.getAmount(), row.getCurrency(), row.getEventName(), row.getTransactionId()));
        assertEquals(START.toInstant(), row.getEventStart());
        assertNull(row.getEventEnd());
    }

    @Test
    void shouldAnswerPurchaseInProgressWithoutTransactionIdWhenTheLockIsTaken() {
        // given
        when(lockService.lock(7L, 2000L, TX)).thenThrow(keyViolation("RESERVATION_LOCK.UQ_EVENT_USER"));

        // when
        ReservationException exception = assertThrows(ReservationException.class, () -> reservationService.reserve(request()));

        // then
        assertFailure(exception, ReservationError.PURCHASE_IN_PROGRESS, null);
        verifyNoInteractions(transitions);
        verify(lockService, never()).unlock(any());
    }

    @Test
    void shouldAnswerByTheExistingRowWhenTheSeatKeyExists() throws ReservationException {
        // given
        Reservation existing = Reservation.builder().transactionId("tx-0").status(CONFIRMED).build();
        when(transitions.accept(any(Reservation.class))).thenThrow(keyViolation("RESERVATION.UQ_EVENT_SEAT"));
        when(repeatedRequestAnswer.answer(any(ReservationDTO.class))).thenReturn(existing);

        // when
        Reservation answer = reservationService.reserve(request());

        // then
        assertSame(existing, answer);
        verifyNoInteractions(seatGateway, paymentGateway);
        verify(lockService).unlock(lock);
    }

    // NOTE: T-18
    @Test
    void shouldFailAsServerErrorWhenTheLockInsertBreaksAnotherConstraint() {
        // given
        DataIntegrityViolationException tooLong = new DataIntegrityViolationException("Data too long for column");
        when(lockService.lock(7L, 2000L, TX)).thenThrow(tooLong);

        // when
        DataIntegrityViolationException exception = assertThrows(DataIntegrityViolationException.class,
                                                                  () -> reservationService.reserve(request()));

        // then
        assertSame(tooLong, exception);
        verifyNoInteractions(transitions);
        verify(lockService, never()).unlock(any());
    }

    // NOTE: T-18
    @Test
    void shouldFailAsServerErrorWhenThePendingInsertBreaksAnotherConstraint() {
        // given
        DataIntegrityViolationException otherKey = keyViolation("RESERVATION.TRANSACTION_ID");
        when(transitions.accept(any(Reservation.class))).thenThrow(otherKey);

        // when
        DataIntegrityViolationException exception = assertThrows(DataIntegrityViolationException.class,
                                                                  () -> reservationService.reserve(request()));

        // then
        assertSame(otherKey, exception);
        verifyNoInteractions(repeatedRequestAnswer, seatGateway, paymentGateway);
        verify(lockService).unlock(lock);
    }

    // NOTE: T-20
    @Test
    void shouldKeepTheSaleAnswerWhenTheLockReleaseFails() throws ReservationException {
        // given
        stubPaidPurchase();
        when(seatGateway.confirm(any())).thenReturn(RemoteOutcome.success(123L));
        doThrow(new DataAccessResourceFailureException("database down")).when(lockService).unlock(lock);

        // when
        Reservation confirmed = reservationService.reserve(request());

        // then
        assertEquals(123L, confirmed.getPartnerReservationId());
        verify(transitions).move(confirmed, CONFIRMED, "sale confirmed 123");
        verify(lockService).unlock(lock);
    }

    // NOTE: T-20
    @Test
    void shouldKeepTheReleasedSeatAnswerWhenTheLockReleaseFails() {
        // given
        when(seatGateway.hold(any())).thenReturn(RemoteOutcome.success(HOLD_EXPIRES_AT));
        when(paymentGateway.pay(any(), anyString())).thenReturn(RemoteOutcome.rejected(10101));
        doThrow(new DataAccessResourceFailureException("database down")).when(lockService).unlock(lock);

        // when
        ReservationException exception = assertThrows(ReservationException.class, () -> reservationService.reserve(request()));

        // then
        assertFailure(exception, ReservationError.CARD_LIMIT, TX);
        verify(settlement).cancel(any(), eq("payment rejected 10101"));
        verify(lockService).unlock(lock);
    }

    @Test
    void shouldDeleteTheRowAndAnswerThePartnerCodeWhenTheHoldIsRejected() {
        // given
        when(seatGateway.hold(any())).thenReturn(RemoteOutcome.rejected(90010));

        // when
        ReservationException exception = assertThrows(ReservationException.class, () -> reservationService.reserve(request()));

        // then
        assertFailure(exception, ReservationError.SEAT_RESERVED, TX);
        verify(transitions).move(any(), eq(FAILED), eq("hold rejected 90010"));
        verifyNoInteractions(paymentGateway);
        verify(lockService).unlock(lock);
    }

    @Test
    void shouldKeepThePendingRowAndAnswerPartnerNotAvailableWhenTheHoldOutcomeIsUnknown() {
        // given
        when(seatGateway.hold(any())).thenReturn(RemoteOutcome.unknown());

        // when
        ReservationException exception = assertThrows(ReservationException.class, () -> reservationService.reserve(request()));

        // then
        assertFailure(exception, ReservationError.PARTNER_NOT_AVAILABLE, TX);
        verify(transitions, never()).move(any(), any(), anyString());
        verify(lockService).unlock(lock);
    }

    @ParameterizedTest
    @MethodSource("paymentRejections")
    void shouldCancelTheHoldAndAnswerThePaymentCodeWhenThePaymentIsRejected(int code, ReservationError expected) {
        // given
        when(seatGateway.hold(any())).thenReturn(RemoteOutcome.success(HOLD_EXPIRES_AT));
        when(paymentGateway.pay(any(), anyString())).thenReturn(RemoteOutcome.rejected(code));

        // when
        ReservationException exception = assertThrows(ReservationException.class, () -> reservationService.reserve(request()));

        // then
        assertFailure(exception, expected, TX);
        InOrder order = inOrder(transitions, settlement);
        order.verify(transitions).move(any(), eq(CANCELLING), eq("payment rejected " + code));
        order.verify(settlement).cancel(any(), eq("payment rejected " + code));
        verifyNoMoreInteractions(seatGateway);
    }

    @Test
    void shouldKeepTheHeldRowAndAnswerPendingWhenThePaymentOutcomeIsUnknown() {
        // given
        when(seatGateway.hold(any())).thenReturn(RemoteOutcome.success(HOLD_EXPIRES_AT));
        when(paymentGateway.pay(any(), anyString())).thenReturn(RemoteOutcome.unknown());

        // when
        ReservationException exception = assertThrows(ReservationException.class, () -> reservationService.reserve(request()));

        // then
        assertFailure(exception, ReservationError.OUTCOME_PENDING, TX);
        verify(transitions, never()).move(any(), eq(PAID), anyString());
        verifyNoInteractions(settlement);
    }

    @Test
    void shouldRefundAndAnswerThePartnerCodeWhenTheConfirmIsRejected() {
        // given
        stubPaidPurchase();
        when(seatGateway.confirm(any())).thenReturn(RemoteOutcome.rejected(90090));

        // when
        ReservationException exception = assertThrows(ReservationException.class, () -> reservationService.reserve(request()));

        // then
        assertFailure(exception, ReservationError.EVENT_STARTED, TX);
        InOrder order = inOrder(transitions, settlement);
        order.verify(transitions).move(any(), eq(REFUND_PENDING), eq("confirm rejected 90090"));
        order.verify(settlement).refund(any());
    }

    @Test
    void shouldKeepThePaidRowAndAnswerPendingWhenTheConfirmOutcomeIsUnknown() {
        // given
        stubPaidPurchase();
        when(seatGateway.confirm(any())).thenReturn(RemoteOutcome.unknown());

        // when
        ReservationException exception = assertThrows(ReservationException.class, () -> reservationService.reserve(request()));

        // then
        assertFailure(exception, ReservationError.OUTCOME_PENDING, TX);
        verify(transitions, never()).move(any(), eq(CONFIRMED), anyString());
        verifyNoInteractions(settlement);
    }

    @Test
    void shouldAnswerPendingWhenAnotherWriterMovedTheRow() {
        // given
        when(seatGateway.hold(any())).thenReturn(RemoteOutcome.success(HOLD_EXPIRES_AT));
        doThrow(new ReservationConflictException(TX)).when(transitions).move(any(), eq(HELD), anyString());

        // when
        ReservationException exception = assertThrows(ReservationException.class, () -> reservationService.reserve(request()));

        // then
        assertFailure(exception, ReservationError.OUTCOME_PENDING, TX);
        verifyNoInteractions(paymentGateway);
        verify(lockService).unlock(lock);
    }

    private void stubPaidPurchase() {
        when(seatGateway.hold(any())).thenReturn(RemoteOutcome.success(HOLD_EXPIRES_AT));
        when(paymentGateway.pay(any(), anyString())).thenReturn(RemoteOutcome.success(true));
    }

    private static DataIntegrityViolationException keyViolation(String constraintName) {
        SQLException duplicate = new SQLException("Duplicate entry", "23000", 1062);
        return new DataIntegrityViolationException("could not execute statement",
                new ConstraintViolationException("could not execute statement", duplicate, constraintName));
    }

    private static void assertFailure(ReservationException exception, ReservationError error, String transactionId) {
        assertEquals(error, exception.getReservationError());
        assertEquals(transactionId, exception.getTransactionId());
    }

    private static ReservationDTO request() {
        return ReservationDTO.builder()
                             .eventId(7L)
                             .seatCode("S1")
                             .userId(2000L)
                             .cardId("C0002")
                             .amount(new BigDecimal("2000"))
                             .currency("HUF")
                             .eventName("Concert")
                             .startTime(START)
                             .transactionId(TX)
                             .token(TOKEN)
                             .build();
    }
}
