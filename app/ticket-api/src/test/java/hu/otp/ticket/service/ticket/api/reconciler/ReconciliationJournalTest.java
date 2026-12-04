package hu.otp.ticket.service.ticket.api.reconciler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;

import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalType;
import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.model.ReservationStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ReconciliationJournalTest {

    @Mock
    private JournalService journalService;

    private final Reservation reservation = Reservation.builder().transactionId("tx-1").userId(3000L)
                                                       .status(ReservationStatus.CONFIRMED).build();

    @Test
    void shouldJournalTheMoveAsReconciliation() {
        // when
        new ReconciliationJournal(journalService).moved(reservation, ReservationStatus.PAID);

        // then
        Journal journal = saved();
        assertEquals(JournalType.RECONCILIATION, journal.getType());
        assertEquals("TICKET-API", journal.getApplication());
        assertEquals("3000", journal.getUser());
        assertEquals("Reservation tx-1 moved from PAID to CONFIRMED by the reconciler", journal.getContent());
    }

    @Test
    void shouldJournalTheAlertAsError() {
        // when
        new ReconciliationJournal(journalService).alert(reservation, "cancel refused");

        // then
        Journal journal = saved();
        assertEquals(JournalType.ERROR, journal.getType());
        assertEquals("Reservation tx-1 needs attention: cancel refused", journal.getContent());
    }

    private Journal saved() {
        ArgumentCaptor<Journal> captor = ArgumentCaptor.forClass(Journal.class);
        verify(journalService).save(captor.capture());
        return captor.getValue();
    }
}
