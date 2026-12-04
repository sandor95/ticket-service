package hu.otp.ticket.service.ticket.api.reconciler;

import static hu.otp.ticket.service.ticket.api.model.ReservationStatus.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import hu.otp.ticket.service.core.api.client.model.PaymentStatusDTO;
import hu.otp.ticket.service.core.api.client.model.PaymentStatusDTO.StatusEnum;
import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.model.ReservationStatus;
import hu.otp.ticket.service.ticket.api.reservation.ReservationReasons;
import hu.otp.ticket.service.ticket.api.reservation.ReservationSettlement;
import hu.otp.ticket.service.ticket.api.reservation.ReservationTransitionService;
import hu.otp.ticket.service.ticket.api.reservation.model.RemoteOutcome;
import hu.otp.ticket.service.ticket.api.reservation.remote.PaymentGateway;
import hu.otp.ticket.service.ticket.api.reservation.remote.SeatGateway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class ReconciliationHandlerTest {

    @Mock
    private SeatGateway seatGateway;

    @Mock
    private PaymentGateway paymentGateway;

    @Mock
    private ReservationTransitionService transitions;

    @Mock
    private ReservationSettlement settlement;

    @Mock
    private ReconciliationJournal journal;

    @InjectMocks
    private ReconciliationHandler handler;

    @Test
    void shouldCancelThePendingRowForUnknownHoldOutcome() {
        // given
        Reservation reservation = row(PENDING);
        moves();
        when(settlement.cancel(reservation, ReservationReasons.HOLD_OUTCOME_UNKNOWN)).thenReturn(true);

        // when
        handler.handle(reservation);

        // then
        verify(transitions).move(reservation, CANCELLING, ReservationReasons.HOLD_OUTCOME_UNKNOWN);
        verify(journal).moved(reservation, PENDING);
        verify(journal).moved(reservation, CANCELLING);
    }

    @Test
    void shouldJournalNoSettlementWhenTheCancelStaysOpen() {
        // given
        Reservation reservation = row(PENDING);
        moves();
        when(settlement.cancel(any(), anyString())).thenReturn(false);

        // when
        handler.handle(reservation);

        // then
        verify(journal).moved(reservation, PENDING);
        verifyNoMoreInteractions(journal);
    }

    @Test
    void shouldWaitWhileThePaymentStatusIsUnknown(CapturedOutput output) {
        // given
        Reservation reservation = row(HELD);
        when(paymentGateway.status(reservation)).thenReturn(RemoteOutcome.unknown());

        // when
        handler.handle(reservation);

        // then
        verifyNoInteractions(transitions, settlement, seatGateway, journal);
        assertStays(output, "HELD: payment status unknown");
    }

    @Test
    void shouldWaitWhileThePaymentIsInProgress(CapturedOutput output) {
        // given
        Reservation reservation = row(HELD);
        when(paymentGateway.status(reservation)).thenReturn(payment(StatusEnum.IN_PROGRESS));

        // when
        handler.handle(reservation);

        // then
        verifyNoInteractions(transitions, settlement, seatGateway, journal);
        assertStays(output, "HELD: payment in progress");
    }

    @Test
    void shouldAlertWhenCoreApiReportsTheHeldRowRefunded() {
        // given
        Reservation reservation = row(HELD);
        when(paymentGateway.status(reservation)).thenReturn(payment(StatusEnum.REFUNDED));

        // when
        handler.handle(reservation);

        // then
        verify(journal).alert(reservation, "core-api reports the payment REFUNDED while the row is HELD");
        verifyNoInteractions(transitions, settlement, seatGateway);
    }

    @Test
    void shouldConfirmTheHeldRowWhosePaymentIsPaid() {
        // given
        Reservation reservation = row(HELD);
        moves();
        when(paymentGateway.status(reservation)).thenReturn(payment(StatusEnum.PAID));
        when(seatGateway.confirm(reservation)).thenReturn(RemoteOutcome.success(77L));

        // when
        handler.handle(reservation);

        // then
        verify(transitions).move(reservation, PAID, ReservationReasons.PAYMENT_FOUND_PAID);
        verify(transitions).move(reservation, CONFIRMED, ReservationReasons.saleConfirmed(77L));
        assertEquals(77L, reservation.getPartnerReservationId());
        verify(journal).moved(reservation, HELD);
        verify(journal).moved(reservation, PAID);
    }

    @Test
    void shouldCancelTheHeldRowWhosePaymentIsRejected() {
        // given
        Reservation reservation = row(HELD);
        moves();
        when(paymentGateway.status(reservation)).thenReturn(RemoteOutcome.success(
                new PaymentStatusDTO().status(StatusEnum.REJECTED).errorCode(10101)));

        // when
        handler.handle(reservation);

        // then
        verify(transitions).move(reservation, CANCELLING, ReservationReasons.paymentRejected(10101));
        verify(settlement).cancel(reservation, ReservationReasons.paymentRejected(10101));
    }

    @Test
    void shouldCancelTheHeldRowWhosePaymentIsVoided() {
        // given
        Reservation reservation = row(HELD);
        moves();
        when(paymentGateway.status(reservation)).thenReturn(payment(StatusEnum.VOIDED));

        // when
        handler.handle(reservation);

        // then
        verify(transitions).move(reservation, CANCELLING, ReservationReasons.PAYMENT_VOIDED);
        verify(settlement).cancel(reservation, ReservationReasons.PAYMENT_VOIDED);
    }

    @Test
    void shouldVoidTheMissingPaymentAndCancel() {
        // given
        Reservation reservation = row(HELD);
        moves();
        when(paymentGateway.status(reservation)).thenReturn(payment(StatusEnum.NOT_FOUND));
        when(paymentGateway.voidPayment(reservation)).thenReturn(payment(StatusEnum.VOIDED));

        // when
        handler.handle(reservation);

        // then
        verify(transitions).move(reservation, CANCELLING, ReservationReasons.PAYMENT_VOIDED);
        verify(settlement).cancel(reservation, ReservationReasons.PAYMENT_VOIDED);
    }

    @Test
    void shouldConfirmWhenTheVoidFindsThePaymentPaid() {
        // given
        Reservation reservation = row(HELD);
        moves();
        when(paymentGateway.status(reservation)).thenReturn(payment(StatusEnum.NOT_FOUND));
        when(paymentGateway.voidPayment(reservation)).thenReturn(payment(StatusEnum.PAID));
        when(seatGateway.confirm(reservation)).thenReturn(RemoteOutcome.success(78L));

        // when
        handler.handle(reservation);

        // then
        verify(transitions).move(reservation, PAID, ReservationReasons.PAYMENT_FOUND_PAID);
        verify(transitions).move(reservation, CONFIRMED, ReservationReasons.saleConfirmed(78L));
    }

    @Test
    void shouldWaitWhenTheVoidOutcomeIsUnknown(CapturedOutput output) {
        // given
        Reservation reservation = row(HELD);
        when(paymentGateway.status(reservation)).thenReturn(payment(StatusEnum.NOT_FOUND));
        when(paymentGateway.voidPayment(reservation)).thenReturn(RemoteOutcome.unknown());

        // when
        handler.handle(reservation);

        // then
        verifyNoInteractions(transitions, settlement, seatGateway, journal);
        assertStays(output, "HELD: void outcome unknown");
    }

    @ParameterizedTest
    @EnumSource(value = StatusEnum.class, names = {"REFUNDED", "IN_PROGRESS", "NOT_FOUND"})
    void shouldWaitWhenTheVoidReportsAnotherStatus(StatusEnum status, CapturedOutput output) {
        // given
        Reservation reservation = row(HELD);
        when(paymentGateway.status(reservation)).thenReturn(payment(StatusEnum.NOT_FOUND));
        when(paymentGateway.voidPayment(reservation)).thenReturn(payment(status));

        // when
        handler.handle(reservation);

        // then
        verifyNoInteractions(transitions, settlement, seatGateway, journal);
        assertStays(output, "HELD: payment " + status);
    }

    @Test
    void shouldRefundThePaidRowWhoseConfirmIsRejected() {
        // given
        Reservation reservation = row(PAID);
        moves();
        when(seatGateway.confirm(reservation)).thenReturn(RemoteOutcome.rejected(90010));
        when(settlement.refund(reservation)).thenReturn(true);

        // when
        handler.handle(reservation);

        // then
        verify(transitions).move(reservation, REFUND_PENDING, ReservationReasons.confirmRejected(90010));
        verify(journal).moved(reservation, PAID);
        verify(journal).moved(reservation, REFUND_PENDING);
    }

    @Test
    void shouldWaitWhileTheConfirmOutcomeIsUnknown(CapturedOutput output) {
        // given
        Reservation reservation = row(PAID);
        when(seatGateway.confirm(reservation)).thenReturn(RemoteOutcome.unknown());

        // when
        handler.handle(reservation);

        // then
        verifyNoInteractions(transitions, settlement, journal);
        assertStays(output, "PAID: confirm outcome unknown");
    }

    @Test
    void shouldFinishTheCancelWithTheReasonFromTheHistory() {
        // given
        Reservation reservation = row(CANCELLING);
        when(transitions.cancellingReason(reservation)).thenReturn("payment rejected 10101");
        when(settlement.cancel(reservation, "payment rejected 10101")).thenReturn(true);

        // when
        handler.handle(reservation);

        // then
        verify(journal).moved(reservation, CANCELLING);
    }

    @Test
    void shouldFinishTheRefund() {
        // given
        Reservation reservation = row(REFUND_PENDING);
        when(settlement.refund(reservation)).thenReturn(false);

        // when
        handler.handle(reservation);

        // then
        verify(settlement).refund(reservation);
        verifyNoInteractions(journal);
    }

    @ParameterizedTest
    @EnumSource(value = ReservationStatus.class, names = {"CONFIRMED", "CANCELLED", "REFUNDED", "FAILED"})
    void shouldLeaveTerminalRowsAlone(ReservationStatus status, CapturedOutput output) {
        // when
        handler.handle(row(status));

        // then
        verifyNoInteractions(transitions, settlement, seatGateway, paymentGateway, journal);
        assertStays(output, status + ": nothing to reconcile");
    }

    // NOTE: a waiting row changes nothing; the log line is the operator's only trace of why it waits
    private static void assertStays(CapturedOutput output, String statusAndWhy) {
        assertTrue(output.getOut().contains("Reservation tx-1 stays " + statusAndWhy), output::getOut);
    }

    private void moves() {
        doAnswer(invocation -> {
            Reservation reservation = invocation.getArgument(0);
            reservation.setStatus(invocation.getArgument(1));
            return null;
        }).when(transitions).move(any(), any(), anyString());
    }

    private static RemoteOutcome<PaymentStatusDTO> payment(StatusEnum status) {
        return RemoteOutcome.success(new PaymentStatusDTO().status(status));
    }

    private static Reservation row(ReservationStatus status) {
        return Reservation.builder().transactionId("tx-1").userId(3000L).status(status).build();
    }
}
