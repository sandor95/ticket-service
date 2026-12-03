package hu.otp.ticket.service.ticket.api.reservation;

import static hu.otp.ticket.service.ticket.api.model.ReservationStatus.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.stream.Stream;

import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.model.ReservationStatus;
import hu.otp.ticket.service.ticket.api.persistentlayer.ReservationRepository;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationException;
import hu.otp.ticket.service.ticket.api.reservation.model.ReservationDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RepeatedRequestAnswerTest {

    @Mock
    private ReservationRepository reservationRepository;

    @InjectMocks
    private RepeatedRequestAnswer repeatedRequestAnswer;

    // NOTE: plan section 4 step 3
    static Stream<Arguments> answersOfTheSameUser() {
        return Stream.of(
                Arguments.of(HELD, ReservationError.OUTCOME_PENDING),
                Arguments.of(PAID, ReservationError.OUTCOME_PENDING),
                Arguments.of(PENDING, ReservationError.PURCHASE_IN_PROGRESS),
                Arguments.of(CANCELLING, ReservationError.PURCHASE_IN_PROGRESS),
                Arguments.of(REFUND_PENDING, ReservationError.SEAT_RESERVED));
    }

    @Test
    void shouldReturnTheConfirmedEarlierPurchaseOfTheSameUser() throws ReservationException {
        Reservation existing = existing(2000L, CONFIRMED);
        when(reservationRepository.findByEventIdAndSeatCode(7L, "S1")).thenReturn(Optional.of(existing));

        assertSame(existing, repeatedRequestAnswer.answer(request()));
    }

    @ParameterizedTest
    @MethodSource("answersOfTheSameUser")
    void shouldAnswerByTheStatusOfTheEarlierPurchaseWithItsTransactionId(ReservationStatus status, ReservationError expected) {
        when(reservationRepository.findByEventIdAndSeatCode(7L, "S1")).thenReturn(Optional.of(existing(2000L, status)));

        ReservationException exception = assertThrows(ReservationException.class, () -> repeatedRequestAnswer.answer(request()));

        assertEquals(expected, exception.getReservationError());
        assertEquals("tx-0", exception.getTransactionId());
    }

    @Test
    void shouldAnswerSeatReservedWithoutTransactionIdForAnotherUsersPurchase() {
        when(reservationRepository.findByEventIdAndSeatCode(7L, "S1")).thenReturn(Optional.of(existing(3000L, HELD)));

        ReservationException exception = assertThrows(ReservationException.class, () -> repeatedRequestAnswer.answer(request()));

        assertEquals(ReservationError.SEAT_RESERVED, exception.getReservationError());
        assertNull(exception.getTransactionId());
    }

    @Test
    void shouldAnswerPurchaseInProgressWhenTheEarlierRowWasReleasedMeanwhile() {
        when(reservationRepository.findByEventIdAndSeatCode(7L, "S1")).thenReturn(Optional.empty());

        ReservationException exception = assertThrows(ReservationException.class, () -> repeatedRequestAnswer.answer(request()));

        assertEquals(ReservationError.PURCHASE_IN_PROGRESS, exception.getReservationError());
        assertNull(exception.getTransactionId());
    }

    private static Reservation existing(long userId, ReservationStatus status) {
        return Reservation.builder().transactionId("tx-0").userId(userId).status(status).build();
    }

    private static ReservationDTO request() {
        return ReservationDTO.builder().eventId(7L).seatCode("S1").userId(2000L).transactionId("tx-1").build();
    }
}
