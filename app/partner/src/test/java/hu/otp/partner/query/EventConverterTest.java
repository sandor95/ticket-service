package hu.otp.partner.query;

import static hu.otp.partner.knownobject.Events.*;
import static hu.otp.partner.knownobject.Tickets.*;
import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import hu.otp.partner.common.model.Event;
import hu.otp.partner.common.model.Seat;
import hu.otp.partner.common.model.Ticket;
import hu.otp.partner.query.model.EventDTO;
import hu.otp.partner.query.model.EventDataDTO;
import hu.otp.partner.query.model.EventDetailsDataDTO;
import hu.otp.partner.query.model.SeatDTO;
import hu.otp.ticket.service.model.Currency;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;

class EventConverterTest {

    final EventConverter converter = new EventConverter(new EventMapperImpl());

    @Test
    void shouldConvertEntityToDto() {
        EventDataDTO eventListDTO = converter.convertToEventListDTO(List.of(_30Y_CONCERT, BETON_HOFI_CONCERT));

        assertNotNull(eventListDTO);
        assertEquals(2, eventListDTO.getData().size());
        assertTrue(eventListDTO.isSuccess());

        EventDTO actual30Y = findEvent(eventListDTO, _30Y_CONCERT.getId());
        EventDTO actualBetonHofi = findEvent(eventListDTO, BETON_HOFI_CONCERT.getId());
        assertEquals(_30Y_CONCERT_DTO, actual30Y);
        assertEquals(BETON_HOFI_CONCERT_DTO, actualBetonHofi);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void shouldReturnEmptyDataWhenCalledWithNullOrEmptyList(List<Event> events) {
        EventDataDTO eventListDTO = converter.convertToEventListDTO(events);

        assertNotNull(eventListDTO);
        assertTrue(eventListDTO.isSuccess());
        assertTrue(eventListDTO.getData().isEmpty());
    }


    @Test
    void shouldConvertEntityToDetailsDto() {
        EventDetailsDataDTO detailsListDTO = converter.convertToEventDetailsListDTO(_30Y_CONCERT);

        assertNotNull(detailsListDTO);
        assertNotNull(detailsListDTO.getData());
        assertTrue(detailsListDTO.isSuccess());

        SeatDTO seat1 = findSeat(detailsListDTO, TICKET_S1_DTO.id());
        SeatDTO seat2 = findSeat(detailsListDTO, TICKET_S2_DTO.id());
        SeatDTO seat3 = findSeat(detailsListDTO, TICKET_S3_DTO.id());
        SeatDTO seat4 = findSeat(detailsListDTO, TICKET_S4_DTO.id());

        assertEquals(TICKET_S1_DTO, seat1);
        assertEquals(TICKET_S2_DTO, seat2);
        assertEquals(TICKET_S3_DTO, seat3);
        assertEquals(TICKET_S4_DTO, seat4);
    }

    @Test
    void shouldSortEventsByIdWhenConvertingTheEventList() {
        EventDataDTO eventListDTO = converter.convertToEventListDTO(List.of(BETON_HOFI_CONCERT, _30Y_CONCERT));

        List<Long> eventIds = eventListDTO.getData().stream().map(EventDTO::eventId).toList();
        assertEquals(List.of(_30Y_CONCERT.getId(), BETON_HOFI_CONCERT.getId()), eventIds);
    }

    @Test
    void shouldSortSeatsByPrefixAndNumberWhenConvertingEventDetails() {
        Event event = Event.builder().id(1L).tickets(tickets("S10", "S2", "VIP", "S1", "S", "B3")).build();

        EventDetailsDataDTO detailsListDTO = converter.convertToEventDetailsListDTO(event);

        List<String> seatCodes = detailsListDTO.getData().seats().stream().map(SeatDTO::id).toList();
        assertEquals(List.of("B3", "S", "S1", "S2", "S10", "VIP"), seatCodes);
    }

    @Test
    void shouldReportHeldSeatAsReservedWhenConvertingEventDetails() {
        Ticket held = Ticket.builder().price(BigDecimal.ONE).currency(Currency.HUF).seat(Seat.builder().seatCode("S1").build())
                            .holdTxId("tx-1").build();
        Ticket free = Ticket.builder().price(BigDecimal.ONE).currency(Currency.HUF).seat(Seat.builder().seatCode("S2").build())
                            .build();
        Event event = Event.builder().id(1L).tickets(Set.of(held, free)).build();

        List<SeatDTO> seats = List.copyOf(converter.convertToEventDetailsListDTO(event).getData().seats());

        assertTrue(seats.get(0).reserved());
        assertFalse(seats.get(1).reserved());
    }

    @Test
    void shouldWritePriceWithoutDatabaseScaleWhenConvertingEventDetails() {
        Ticket whole = Ticket.builder().price(new BigDecimal("4590.0000")).currency(Currency.HUF)
                             .seat(Seat.builder().seatCode("S1").build()).build();
        Ticket fractional = Ticket.builder().price(new BigDecimal("1999.5000")).currency(Currency.HUF)
                                  .seat(Seat.builder().seatCode("S2").build()).build();
        Event event = Event.builder().id(1L).tickets(Set.of(whole, fractional)).build();

        List<SeatDTO> seats = List.copyOf(converter.convertToEventDetailsListDTO(event).getData().seats());

        assertEquals("4590", seats.get(0).price().toString());
        assertEquals("1999.5", seats.get(1).price().toString());
    }

    private static Set<Ticket> tickets(String... seatCodes) {
        return Set.of(seatCodes).stream()
                  .map(code -> Ticket.builder()
                                     .price(BigDecimal.ONE)
                                     .currency(Currency.HUF)
                                     .seat(Seat.builder().seatCode(code).build())
                                     .build())
                  .collect(Collectors.toSet());
    }

    @Test
    void shouldReturnNullDataWhenCalledWithNullEvent() {
        EventDetailsDataDTO detailsListDTO = converter.convertToEventDetailsListDTO(null);

        assertNotNull(detailsListDTO);
        assertTrue(detailsListDTO.isSuccess());
        assertNull(detailsListDTO.getData());
    }

    private EventDTO findEvent(EventDataDTO eventListDTO, Long eventId) {
        return eventListDTO.getData().stream()
                            .filter(e -> e.eventId().equals(eventId))
                            .findFirst()
                            .orElseThrow(() -> new AssertionError("Event not found with ID: " + eventId));
    }

    private SeatDTO findSeat(EventDetailsDataDTO detailsListDTO, String seatCode) {
        return detailsListDTO.getData().seats().stream()
                            .filter(seat -> seat.id().equals(seatCode))
                            .findFirst()
                            .orElseThrow(() -> new AssertionError("Seat not found with ID: " + seatCode));
    }
}