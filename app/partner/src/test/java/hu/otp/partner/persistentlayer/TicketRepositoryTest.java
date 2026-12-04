package hu.otp.partner.persistentlayer;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

import java.util.Optional;

import hu.otp.partner.common.model.Ticket;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TicketRepositoryTest {

    TicketRepository repository;

    @BeforeEach
    void setUp() {
        repository = mock(TicketRepository.class);
        when(repository.lockByEventIdAndSeatCode(2L, "S1")).thenCallRealMethod();
    }

    @Test
    void shouldLockTheTicketOfTheEventAndTheSeatIdWhenSeatCodeIsKnown() {
        // given
        Ticket ticket = Ticket.builder().id(7L).build();
        when(repository.findSeatIdByCode("S1")).thenReturn(Optional.of(11L));
        when(repository.lockByEventIdAndSeatId(2L, 11L)).thenReturn(Optional.of(ticket));

        // when
        Optional<Ticket> locked = repository.lockByEventIdAndSeatCode(2L, "S1");

        // then
        assertSame(ticket, locked.orElseThrow());
    }

    @Test
    void shouldLockNothingWhenSeatCodeIsUnknown() {
        // given
        when(repository.findSeatIdByCode("S1")).thenReturn(Optional.empty());

        // when
        Optional<Ticket> locked = repository.lockByEventIdAndSeatCode(2L, "S1");

        // then
        assertTrue(locked.isEmpty());
        verify(repository, never()).lockByEventIdAndSeatId(anyLong(), anyLong());
    }
}
