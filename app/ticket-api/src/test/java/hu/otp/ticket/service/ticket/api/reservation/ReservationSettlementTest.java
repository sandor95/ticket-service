package hu.otp.ticket.service.ticket.api.reservation;

import static hu.otp.ticket.service.ticket.api.model.ReservationStatus.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalType;
import hu.otp.ticket.service.partner.client.model.TicketStatusDTO.StatusEnum;
import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationConflictException;
import hu.otp.ticket.service.ticket.api.reservation.model.RemoteOutcome;
import hu.otp.ticket.service.ticket.api.reservation.remote.PaymentGateway;
import hu.otp.ticket.service.ticket.api.reservation.remote.SeatGateway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ReservationSettlementTest {

    private static final String REASON = "payment rejected 10101";

    @Mock
    private SeatGateway seatGateway;

    @Mock
    private PaymentGateway paymentGateway;

    @Mock
    private ReservationTransitionService transitions;

    @Mock
    private JournalService journalService;

    @InjectMocks
    private ReservationSettlement settlement;

    private final Reservation reservation = Reservation.builder().transactionId("tx-1").userId(2000L).status(CANCELLING).build();

    @Test
    void shouldReleaseTheRowWhenThePartnerFreedTheSeat() {
        when(seatGateway.cancel(reservation, REASON)).thenReturn(RemoteOutcome.success(StatusEnum.FREE));

        assertTrue(settlement.cancel(reservation, REASON));

        verify(transitions).move(reservation, CANCELLED, "seat released");
    }

    @Test
    void shouldReleaseTheRowWhenThePartnerHadNothingToCancel() {
        when(seatGateway.cancel(reservation, REASON)).thenReturn(RemoteOutcome.success(StatusEnum.NOTHING_TO_CANCEL));

        settlement.cancel(reservation, REASON);

        verify(transitions).move(reservation, CANCELLED, "nothing to release");
    }

    @Test
    void shouldReportSoldSeatThatCannotBeCancelledAndKeepTheRow() {
        when(seatGateway.cancel(reservation, REASON)).thenReturn(RemoteOutcome.rejected(90011));

        assertFalse(settlement.cancel(reservation, REASON));

        verifyNoInteractions(transitions);
        assertTrue(journaledError().getContent().contains("90011"));
    }

    @Test
    void shouldKeepTheRowWhenTheCancelOutcomeIsUnknown() {
        when(seatGateway.cancel(reservation, REASON)).thenReturn(RemoteOutcome.unknown());

        assertFalse(settlement.cancel(reservation, REASON));

        verifyNoInteractions(transitions, journalService);
    }

    @Test
    void shouldIgnoreTheCancelOfRowAnotherWriterSettled() {
        when(seatGateway.cancel(reservation, REASON)).thenReturn(RemoteOutcome.success(StatusEnum.FREE));
        doThrow(new ReservationConflictException("tx-1")).when(transitions).move(reservation, CANCELLED, "seat released");

        assertFalse(settlement.cancel(reservation, REASON));

        verifyNoInteractions(journalService);
    }

    @Test
    void shouldReleaseTheRowWhenThePaymentWasRefunded() {
        when(paymentGateway.refund(reservation)).thenReturn(RemoteOutcome.success(true));

        assertTrue(settlement.refund(reservation));

        verify(transitions).move(reservation, REFUNDED, "payment refunded");
    }

    @Test
    void shouldReportRefusedRefundAndKeepTheRow() {
        when(paymentGateway.refund(reservation)).thenReturn(RemoteOutcome.rejected(10108));

        assertFalse(settlement.refund(reservation));

        verifyNoInteractions(transitions);
        Journal journal = journaledError();
        assertTrue(journal.getContent().contains("refused the refund (10108)"));
        assertEquals("2000", journal.getUser());
    }

    @Test
    void shouldKeepTheRowWhenTheRefundOutcomeIsUnknown() {
        when(paymentGateway.refund(reservation)).thenReturn(RemoteOutcome.unknown());

        assertFalse(settlement.refund(reservation));

        verifyNoInteractions(transitions, journalService);
    }

    private Journal journaledError() {
        ArgumentCaptor<Journal> journal = ArgumentCaptor.forClass(Journal.class);
        verify(journalService).save(journal.capture());
        assertEquals(JournalType.ERROR, journal.getValue().getType());
        return journal.getValue();
    }
}
