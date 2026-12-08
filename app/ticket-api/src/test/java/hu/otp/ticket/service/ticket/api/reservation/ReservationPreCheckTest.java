package hu.otp.ticket.service.ticket.api.reservation;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import hu.otp.ticket.service.partner.client.model.EventDTO;
import hu.otp.ticket.service.partner.client.model.EventDetailsDTO;
import hu.otp.ticket.service.partner.client.model.SeatDTO;
import hu.otp.ticket.service.ticket.api.exception.PartnerRejectedException;
import hu.otp.ticket.service.ticket.api.persistentlayer.DatabaseClock;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationException;
import hu.otp.ticket.service.ticket.api.reservation.model.ReservationDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ReservationPreCheckTest {

    private static final long EVENT_ID = 1L;

    private static final String SEAT_CODE = "S7";

    private static final Instant NOW = Instant.parse("2026-12-03T12:00:00Z");

    private static final Instant START = NOW.plusSeconds(3600);

    @Mock
    private PartnerGateway partnerGateway;

    @Mock
    private DatabaseClock clock;

    @InjectMocks
    private ReservationServiceImpl reservationService;

    @Test
    void shouldStoreTheEventDataAndTheSeatPriceEvenForSeatReportedAsReserved() throws ReservationException {
        // given
        stubEvent(event(START, START.plusSeconds(7200)), seat(SEAT_CODE, true));
        ReservationDTO dto = request();

        // when
        reservationService.checkSeatAvailable(dto);

        // then
        assertEquals("Concert", dto.getEventName());
        assertEquals(START, dto.getStartTime().toInstant());
        assertEquals(START.plusSeconds(7200), dto.getEndTime().toInstant());
        assertEquals(new BigDecimal("2000"), dto.getAmount());
        assertEquals("HUF", dto.getCurrency());
    }

    @Test
    void shouldLeaveTheEndEmptyWhenTheEventHasNoEnd() throws ReservationException {
        // given
        stubEvent(event(START, null), seat(SEAT_CODE, false));
        ReservationDTO dto = request();

        // when
        reservationService.checkSeatAvailable(dto);

        // then
        assertNull(dto.getEndTime());
    }

    @Test
    void shouldRejectEventStartingNowAsStarted() {
        // given
        when(partnerGateway.getAllEvents()).thenReturn(Optional.of(List.of(event(NOW, null))));
        when(clock.now()).thenReturn(NOW);

        // when, then
        assertRejected(ReservationError.EVENT_STARTED);
    }

    @Test
    void shouldRejectUnknownEvent() {
        // given
        EventDTO other = event(START, null);
        other.setEventId(99L);
        when(partnerGateway.getAllEvents()).thenReturn(Optional.of(List.of(other)));

        // when, then
        assertRejected(ReservationError.EVENT_NOT_EXISTS);
    }

    // NOTE: T-17: a 2xx answer without success is no definite rejection
    @Test
    void shouldAnswerPartnerNotAvailableWhenThePartnerListsNoEvents() {
        // given
        when(partnerGateway.getAllEvents()).thenReturn(Optional.empty());

        // when, then
        assertRejected(ReservationError.PARTNER_NOT_AVAILABLE);
    }

    // NOTE: T-17
    @Test
    void shouldAnswerPartnerNotAvailableWhenThePartnerGivesNoEventDetails() {
        // given
        when(partnerGateway.getAllEvents()).thenReturn(Optional.of(List.of(event(START, null))));
        when(clock.now()).thenReturn(NOW);
        when(partnerGateway.getEvent(EVENT_ID)).thenReturn(Optional.empty());

        // when, then
        assertRejected(ReservationError.PARTNER_NOT_AVAILABLE);
    }

    @Test
    void shouldRejectUnknownSeat() {
        // given
        stubEvent(event(START, null), seat("S9", false));

        // when, then
        assertRejected(ReservationError.SEAT_NOT_EXISTS);
    }

    @Test
    void shouldRejectSeatOfEventWithoutSeats() {
        // given
        when(partnerGateway.getAllEvents()).thenReturn(Optional.of(List.of(event(START, null))));
        when(clock.now()).thenReturn(NOW);
        EventDetailsDTO details = new EventDetailsDTO();
        details.setSeats(null);
        when(partnerGateway.getEvent(EVENT_ID)).thenReturn(Optional.of(details));

        // when, then
        assertRejected(ReservationError.SEAT_NOT_EXISTS);
    }

    // NOTE: m-1 (D29-6): the price is copied in its normalized form
    @Test
    void shouldCopyTheFractionalSeatPriceNormalized() throws ReservationException {
        // given
        SeatDTO seat = seat(SEAT_CODE, false);
        seat.setPrice(new BigDecimal("1999.50"));
        stubEvent(event(START, null), seat);
        ReservationDTO dto = request();

        // when
        reservationService.checkSeatAvailable(dto);

        // then
        assertEquals(new BigDecimal("1999.5"), dto.getAmount());
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {"null,HUF", "0,HUF", "-1,HUF", "0.001,HUF", "10000000000000,HUF", "1000,EUR",
                                             "1000,null"})
    void shouldAnswerPartnerNotAvailableWhenTheSeatPriceIsUnusable(BigDecimal price, String currency) {
        // given
        SeatDTO seat = seat(SEAT_CODE, false);
        seat.setPrice(price);
        seat.setCurrency(currency);
        stubEvent(event(START, null), seat);

        // when, then
        assertRejected(ReservationError.PARTNER_NOT_AVAILABLE);
    }

    @Test
    void shouldAnswerThePartnerErrorWithoutTransactionId() {
        // given
        when(partnerGateway.getAllEvents()).thenThrow(new PartnerRejectedException(ReservationError.PARTNER_NOT_AVAILABLE));

        // when, then
        assertRejected(ReservationError.PARTNER_NOT_AVAILABLE);
    }

    private void assertRejected(ReservationError expected) {
        ReservationException exception = assertThrows(ReservationException.class,
                                                      () -> reservationService.checkSeatAvailable(request()));
        assertEquals(expected, exception.getReservationError());
        assertNull(exception.getTransactionId(), "nothing is stored before the pre-check passed");
    }

    private void stubEvent(EventDTO event, SeatDTO seat) {
        when(partnerGateway.getAllEvents()).thenReturn(Optional.of(List.of(event)));
        when(clock.now()).thenReturn(NOW);
        EventDetailsDTO details = new EventDetailsDTO();
        details.setSeats(List.of(seat));
        when(partnerGateway.getEvent(EVENT_ID)).thenReturn(Optional.of(details));
    }

    private static EventDTO event(Instant start, Instant end) {
        EventDTO event = new EventDTO();
        event.setEventId(EVENT_ID);
        event.setTitle("Concert");
        event.setStartTimeStamp(start.toEpochMilli());
        event.setEndTimeStamp(end == null ? null : end.toEpochMilli());
        return event;
    }

    private static SeatDTO seat(String code, boolean reserved) {
        SeatDTO seat = new SeatDTO();
        seat.setId(code);
        seat.setReserved(reserved);
        seat.setPrice(new BigDecimal("2000"));
        seat.setCurrency("HUF");
        return seat;
    }

    private static ReservationDTO request() {
        return ReservationDTO.builder().eventId(EVENT_ID).seatCode(SEAT_CODE).userId(2000L).transactionId("tx-1").build();
    }
}
