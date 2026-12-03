package hu.otp.partner.hold;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

import java.util.PrimitiveIterator;
import java.util.stream.LongStream;

import hu.otp.partner.persistentlayer.TicketRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ReservationIdGeneratorTest {

    @Mock
    TicketRepository ticketRepository;

    @Test
    void shouldSkipCandidatesThatAreAlreadyUsed() {
        // given
        PrimitiveIterator.OfLong candidates = LongStream.of(11L, 12L, 13L).iterator();
        ReservationIdGenerator generator = new ReservationIdGenerator(ticketRepository, candidates::nextLong);
        when(ticketRepository.existsByReservationId(anyLong())).thenReturn(true, true, false);

        // when
        Long reservationId = generator.next();

        // then
        assertEquals(13L, reservationId);
        verify(ticketRepository, times(3)).existsByReservationId(anyLong());
    }

    @Test
    void shouldDrawPositiveIdsThatFitTheColumn() {
        // given
        ReservationIdGenerator generator = new ReservationIdConfiguration().reservationIdGenerator(ticketRepository);

        // when
        Long reservationId = generator.next();

        // then
        assertTrue(reservationId >= 1L && reservationId < Integer.MAX_VALUE);
    }
}
