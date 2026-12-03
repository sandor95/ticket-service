package hu.otp.ticket.service.ticket.api.reconciler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import java.time.Duration;
import java.util.List;

import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.model.ReservationStatus;
import hu.otp.ticket.service.ticket.api.persistentlayer.ReservationRepository;
import hu.otp.ticket.service.ticket.api.reservation.ReservationLockService;
import hu.otp.ticket.service.ticket.api.reservation.ReservationTransitionService;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationConflictException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ReconcilerTest {

    private static final Duration MIN_AGE = Duration.ofMinutes(3);

    @Mock
    private ReservationRepository reservationRepository;

    @Mock
    private ReservationTransitionService transitions;

    @Mock
    private ReservationLockService lockService;

    @Mock
    private ReconciliationHandler handler;

    @Mock
    private ReconciliationJournal journal;

    @Test
    void shouldReleaseStaleLocksAndHandleTheDueRowsOldestFirst() {
        // given
        Reservation first = row("tx-1", 0);
        Reservation second = row("tx-2", 0);
        when(reservationRepository.findDueForReconciliation(180_000L, 50)).thenReturn(List.of(first, second));
        countAttempts();

        // when
        int handled = reconciler(Duration.ofMinutes(8)).runRound();

        // then
        assertEquals(2, handled);
        verify(lockService).releaseStaleLocks(MIN_AGE);
        var order = inOrder(transitions, handler);
        order.verify(transitions).countAttempt(first);
        order.verify(handler).handle(first);
        order.verify(transitions).countAttempt(second);
        order.verify(handler).handle(second);
        verifyNoInteractions(journal);
    }

    @Test
    void shouldAlertFromTheConfiguredAttemptOn() {
        // given
        Reservation belowAlert = row("tx-1", 18);
        Reservation atAlert = row("tx-2", 19);
        Reservation pastAlert = row("tx-3", 25);
        when(reservationRepository.findDueForReconciliation(anyLong(), anyInt())).thenReturn(List.of(belowAlert, atAlert,
                                                                                                         pastAlert));
        countAttempts();

        // when
        reconciler(Duration.ofMinutes(8)).runRound();

        // then
        verify(journal, never()).alert(eq(belowAlert), anyString());
        verify(journal).alert(atAlert, "still HELD after 20 reconciliation attempts");
        verify(journal).alert(pastAlert, "still HELD after 26 reconciliation attempts");
        verify(handler, times(3)).handle(any());
    }

    @Test
    void shouldSkipTheRowAnotherWriterMovedAndGoOn() {
        // given
        Reservation moved = row("tx-1", 0);
        Reservation next = row("tx-2", 0);
        when(reservationRepository.findDueForReconciliation(anyLong(), anyInt())).thenReturn(List.of(moved, next));
        doThrow(new ReservationConflictException("tx-1")).when(transitions).countAttempt(moved);

        // when
        int handled = reconciler(Duration.ofMinutes(8)).runRound();

        // then
        assertEquals(1, handled);
        verify(handler, never()).handle(moved);
        verify(handler).handle(next);
    }

    @Test
    void shouldGoOnWhenOneRowFailed() {
        // given
        Reservation failing = row("tx-1", 0);
        Reservation next = row("tx-2", 0);
        when(reservationRepository.findDueForReconciliation(anyLong(), anyInt())).thenReturn(List.of(failing, next));
        doThrow(new IllegalStateException("broken")).when(handler).handle(failing);

        // when
        int handled = reconciler(Duration.ofMinutes(8)).runRound();

        // then
        assertEquals(1, handled);
        verify(handler).handle(next);
    }

    @Test
    void shouldStopTakingRowsWhenTheRoundBudgetHasPassed() {
        // given
        when(reservationRepository.findDueForReconciliation(anyLong(), anyInt())).thenReturn(List.of(row("tx-1", 0)));

        // when
        int handled = reconciler(Duration.ZERO).runRound();

        // then
        assertEquals(0, handled);
        verifyNoInteractions(transitions, handler);
    }

    private void countAttempts() {
        doAnswer(invocation -> {
            Reservation reservation = invocation.getArgument(0);
            reservation.setAttempts(reservation.getAttempts() + 1);
            return null;
        }).when(transitions).countAttempt(any());
    }

    private Reconciler reconciler(Duration roundBudget) {
        return new Reconciler(reservationRepository, transitions, lockService, handler, journal, MIN_AGE, 50, roundBudget, 20);
    }

    private static Reservation row(String transactionId, int attempts) {
        return Reservation.builder().transactionId(transactionId).status(ReservationStatus.HELD).attempts(attempts).build();
    }
}
