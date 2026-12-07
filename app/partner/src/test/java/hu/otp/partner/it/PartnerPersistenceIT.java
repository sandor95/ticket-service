package hu.otp.partner.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import hu.otp.partner.common.model.Event;
import hu.otp.partner.common.model.Ticket;
import hu.otp.partner.persistentlayer.EventRepository;
import hu.otp.partner.persistentlayer.TicketRepository;
import hu.otp.partner.query.EventConverter;
import hu.otp.partner.query.EventMapperImpl;
import hu.otp.partner.query.model.EventDTO;
import hu.otp.partner.query.model.SeatDTO;
import hu.otp.ticket.service.model.Currency;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class PartnerPersistenceIT extends PartnerIntegrationTest {

    private static final Long NEW_YEARS_EVE_ID = 1L;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private TicketRepository ticketRepository;

    @Test
    void shouldLoadSeededEventsRelativeToInitializationWhenDatabaseIsInitialized() {
        Instant now = Instant.now();

        List<Event> events = eventRepository.findAll();

        assertEquals(5, events.size());
        Event newYearsEve = events.stream().filter(event -> NEW_YEARS_EVE_ID.equals(event.getId())).findFirst().orElseThrow();
        assertEquals("Szilveszteri zártkörű rendezvény", newYearsEve.getTitle());
        assertEquals("Greenwich", newYearsEve.getLocation());
        assertTrue(newYearsEve.getEndTime().toInstant().isBefore(now));
        assertEquals(Duration.ofHours(2), Duration.between(newYearsEve.getStartTime(), newYearsEve.getEndTime()));
        List<Event> upcoming = events.stream().filter(event -> !NEW_YEARS_EVE_ID.equals(event.getId())).toList();
        assertTrue(upcoming.stream().allMatch(event -> event.getStartTime().toInstant().isAfter(now)));
    }

    @Test
    void shouldReturnSeededEventsAndSeatsInOrderWhenConverted() {
        EventConverter converter = new EventConverter(new EventMapperImpl());
        Event event = eventRepository.findByIdWithDetails(NEW_YEARS_EVE_ID).orElseThrow();

        List<Long> eventIds = converter.convertToEventListDTO(eventRepository.findAll()).getData().stream()
                                       .map(EventDTO::eventId)
                                       .toList();
        List<String> seatCodes = converter.convertToEventDetailsListDTO(event).getData().seats().stream()
                                          .map(SeatDTO::id)
                                          .toList();

        assertEquals(List.of(1L, 2L, 3L, 4L, 5L), eventIds);
        assertEquals(List.of("S1", "S2", "S3", "S4", "S5", "S6", "S7", "S8", "S9", "S10"), seatCodes);
    }

    @Test
    void shouldLoadTicketsWithSeatsWhenEventIsLoadedWithDetails() {
        Set<String> expectedSeatCodes = Set.of("S1", "S2", "S3", "S4", "S5", "S6", "S7", "S8", "S9", "S10");

        Event event = eventRepository.findByIdWithDetails(NEW_YEARS_EVE_ID).orElseThrow();

        Set<String> seatCodes = event.getTickets().stream()
                                     .map(ticket -> ticket.getSeat().getSeatCode())
                                     .collect(Collectors.toSet());
        assertEquals(expectedSeatCodes, seatCodes);
    }

    @Test
    void shouldFindFreeTicketWhenEventAndSeatCodeMatch() {
        Ticket ticket = ticketRepository.findByEventIdAndSeatId(NEW_YEARS_EVE_ID, "S2").orElseThrow();

        assertNull(ticket.getReservationId());
        assertEquals(0, new BigDecimal("1000").compareTo(ticket.getPrice()));
        assertEquals(Currency.HUF, ticket.getCurrency());
        assertEquals(NEW_YEARS_EVE_ID, ticket.getEvent().getId());
    }

    @Test
    void shouldTellWhetherReservationIdExistsWhenSeededTicketsAreQueried() {
        boolean existing = ticketRepository.existsByReservationId(2L);
        boolean missing = ticketRepository.existsByReservationId(999_999L);

        assertTrue(existing);
        assertFalse(missing);
    }

    @Test
    void shouldStoreReservationIdWhenTicketIsSaved() {
        Long newReservationId = 777_777L;
        Ticket ticket = ticketRepository.findByEventIdAndSeatId(NEW_YEARS_EVE_ID, "S3").orElseThrow();
        ticket.setReservationId(newReservationId);

        ticketRepository.saveAndFlush(ticket);

        assertTrue(ticketRepository.existsByReservationId(newReservationId));
    }
}
