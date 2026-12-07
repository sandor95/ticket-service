package hu.otp.ticket.service.ticket.api.reservation;

import static hu.otp.ticket.service.ticket.api.model.ReservationStatus.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.Optional;

import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.model.ReservationHistory;
import hu.otp.ticket.service.ticket.api.model.ReservationStatus;
import hu.otp.ticket.service.ticket.api.persistentlayer.ReservationHistoryRepository;
import hu.otp.ticket.service.ticket.api.persistentlayer.ReservationRepository;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationConflictException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ReservationTransitionServiceTest {

    private static final String TRANSACTION_ID = "tx-1";

    @Mock
    private ReservationRepository reservationRepository;

    @Mock
    private ReservationHistoryRepository historyRepository;

    @Captor
    private ArgumentCaptor<ReservationHistory> history;

    @Spy
    private ReservationHistoryMapper historyMapper = new ReservationHistoryMapperImpl();

    @InjectMocks
    private ReservationTransitionService service;

    @Test
    void shouldInsertAnAcceptedRequestAsPendingWithItsFirstHistoryRow() {
        // given
        when(reservationRepository.save(any(Reservation.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // when
        Reservation saved = service.accept(reservation(null));

        // then
        assertEquals(PENDING, saved.getStatus());
        verifyHistory(null, PENDING, "request accepted");
    }

    @Test
    void shouldMoveTheRowFromTheReadVersionAndRecordTheReason() {
        // given
        Reservation reservation = reservation(PENDING);
        when(reservationRepository.moveFromReadVersion(reservation, HELD)).thenReturn(1);

        // when
        service.move(reservation, HELD, "seat held until x");

        // then
        assertEquals(HELD, reservation.getStatus());
        assertEquals(4L, reservation.getVersion());
        verifyHistory(PENDING, HELD, "seat held until x");
        verify(reservationRepository, never()).deleteAtReadVersion(any());
    }

    @Test
    void shouldDeleteTheRowWhenTheTargetIsTerminalFailure() {
        // given
        Reservation reservation = reservation(CANCELLING);
        when(reservationRepository.deleteAtReadVersion(reservation)).thenReturn(1);

        // when
        service.move(reservation, CANCELLED, "seat released");

        // then
        assertEquals(CANCELLED, reservation.getStatus());
        verifyHistory(CANCELLING, CANCELLED, "seat released");
        verify(reservationRepository, never()).moveFromReadVersion(any(), any());
    }

    @Test
    void shouldStopWithoutHistoryWhenAnotherWriterMovedTheRowFirst() {
        // given
        Reservation reservation = reservation(HELD);
        when(reservationRepository.moveFromReadVersion(reservation, PAID)).thenReturn(0);

        // when
        ReservationConflictException conflict = assertThrows(ReservationConflictException.class,
                                                             () -> service.move(reservation, PAID, "payment accepted"));

        // then
        assertEquals(TRANSACTION_ID, conflict.getTransactionId());
        assertEquals(HELD, reservation.getStatus());
        assertEquals(3L, reservation.getVersion());
        verifyNoInteractions(historyRepository);
    }

    @Test
    void shouldStopWithoutHistoryWhenTheRowWasDeletedByAnotherWriter() {
        // given
        Reservation reservation = reservation(PENDING);
        when(reservationRepository.deleteAtReadVersion(reservation)).thenReturn(0);

        // when, then
        assertThrows(ReservationConflictException.class, () -> service.move(reservation, FAILED, "hold rejected 90010"));
        verifyNoInteractions(historyRepository);
    }

    @Test
    void shouldRefuseTransitionThePlanDoesNotAllow() {
        // given
        Reservation reservation = reservation(CONFIRMED);

        // when, then
        assertThrows(IllegalStateException.class, () -> service.move(reservation, CANCELLING, "payment voided"));
        verifyNoInteractions(reservationRepository, historyRepository);
    }

    @Test
    void shouldCountTheAttemptAndTakeTheRowOverFromTheReadVersion() {
        // given
        Reservation reservation = reservation(HELD);
        when(reservationRepository.countAttemptAtReadVersion(reservation)).thenReturn(1);

        // when
        service.countAttempt(reservation);

        // then
        assertEquals(1, reservation.getAttempts());
        assertEquals(4L, reservation.getVersion());
        verifyNoInteractions(historyRepository);
    }

    @Test
    void shouldStopTheAttemptWhenAnotherWriterMovedTheRow() {
        // given
        Reservation reservation = reservation(HELD);
        when(reservationRepository.countAttemptAtReadVersion(reservation)).thenReturn(0);

        // when, then
        assertThrows(ReservationConflictException.class, () -> service.countAttempt(reservation));
        assertEquals(0, reservation.getAttempts());
        assertEquals(3L, reservation.getVersion());
    }

    @Test
    void shouldCancelWithTheReasonOfTheLastMoveToCancelling() {
        // given
        ReservationHistory row = ReservationHistory.builder().reason("payment rejected 10101").build();
        when(historyRepository.findFirstByTransactionIdAndToStatusOrderByIdDesc(TRANSACTION_ID, CANCELLING))
                .thenReturn(Optional.of(row));

        // when, then
        assertEquals("payment rejected 10101", service.cancellingReason(reservation(CANCELLING)));
    }

    @Test
    void shouldCancelForUnknownHoldOutcomeWhenTheReasonIsMissing() {
        // given
        when(historyRepository.findFirstByTransactionIdAndToStatusOrderByIdDesc(TRANSACTION_ID, CANCELLING))
                .thenReturn(Optional.empty());

        // when, then
        assertEquals("hold outcome unknown", service.cancellingReason(reservation(CANCELLING)));
    }

    private void verifyHistory(ReservationStatus source, ReservationStatus target, String reason) {
        verify(historyRepository).save(history.capture());
        ReservationHistory row = history.getValue();
        assertEquals(TRANSACTION_ID, row.getTransactionId());
        assertEquals(7L, row.getEventId());
        assertEquals("S1", row.getSeatCode());
        assertEquals(9L, row.getUserId());
        assertEquals(source, row.getFromStatus());
        assertEquals(target, row.getToStatus());
        assertEquals(reason, row.getReason());
        assertNull(row.getCreatedAt());
    }

    private static Reservation reservation(ReservationStatus status) {
        return Reservation.builder()
                          .transactionId(TRANSACTION_ID)
                          .eventId(7L)
                          .seatCode("S1")
                          .userId(9L)
                          .status(status)
                          .version(3L)
                          .build();
    }
}
