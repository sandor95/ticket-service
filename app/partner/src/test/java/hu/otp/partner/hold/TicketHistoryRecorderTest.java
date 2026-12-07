package hu.otp.partner.hold;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;

import hu.otp.partner.common.model.Event;
import hu.otp.partner.common.model.Seat;
import hu.otp.partner.common.model.Ticket;
import hu.otp.partner.common.model.TicketAction;
import hu.otp.partner.common.model.TicketHistory;
import hu.otp.partner.hold.model.TicketRequest;
import hu.otp.partner.persistentlayer.TicketHistoryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TicketHistoryRecorderTest {

    @Mock
    TicketHistoryRepository historyRepository;

    @Spy
    TicketHistoryMapper historyMapper = new TicketHistoryMapperImpl();

    @InjectMocks
    TicketHistoryRecorder recorder;

    @Test
    void shouldStoreOneRowWithTicketCallerTransactionActionAndReason() {
        // given
        Ticket ticket = Ticket.builder()
                              .id(7L)
                              .event(Event.builder().id(2L).build())
                              .seat(Seat.builder().seatCode("S1").build())
                              .build();

        // when
        recorder.record(ticket, new TicketRequest(2L, "S1", "TICKET-API", "tx-1"), TicketAction.HOLD, "held until x");

        // then
        ArgumentCaptor<TicketHistory> row = ArgumentCaptor.forClass(TicketHistory.class);
        verify(historyRepository).save(row.capture());
        assertEquals(7L, row.getValue().getTicketId());
        assertEquals(2L, row.getValue().getEventId());
        assertEquals("S1", row.getValue().getSeatCode());
        assertEquals("TICKET-API", row.getValue().getCaller());
        assertEquals("tx-1", row.getValue().getTransactionId());
        assertEquals(TicketAction.HOLD, row.getValue().getAction());
        assertEquals("held until x", row.getValue().getReason());
    }
}
