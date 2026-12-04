package hu.otp.partner.hold;

import static hu.otp.partner.reservation.exception.ReservationError.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import hu.otp.partner.common.model.Event;
import hu.otp.partner.common.model.Seat;
import hu.otp.partner.common.model.Ticket;
import hu.otp.partner.common.model.TicketAction;
import hu.otp.partner.hold.model.TicketRequest;
import hu.otp.partner.hold.model.TicketStatus;
import hu.otp.partner.hold.model.TicketStatusDTO;
import hu.otp.partner.persistentlayer.DatabaseClock;
import hu.otp.partner.persistentlayer.EventRepository;
import hu.otp.partner.persistentlayer.TicketRepository;
import hu.otp.partner.reservation.exception.ReservationError;
import hu.otp.partner.reservation.exception.ReservationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SeatHoldServiceTest {

    static final Instant NOW = Instant.parse("2026-12-03T10:00:00Z");

    static final Long EVENT_ID = 2L;

    static final String SEAT_CODE = "S1";

    static final String CALLER = "TICKET-API";

    static final String OTHER_CALLER = "OTHER-RESELLER";

    static final String TX = "tx-1";

    static final TicketRequest REQUEST = new TicketRequest(EVENT_ID, SEAT_CODE, CALLER, TX);

    @Mock
    EventRepository eventRepository;

    @Mock
    TicketRepository ticketRepository;

    @Mock
    TicketHistoryRecorder history;

    @Mock
    DatabaseClock clock;

    @Mock
    ReservationIdGenerator reservationIdGenerator;

    SeatHoldService service;

    Event event;

    Ticket ticket;

    @BeforeEach
    void setUp() {
        service = new SeatHoldService(eventRepository, ticketRepository, history, clock, reservationIdGenerator,
                                      Duration.ofMinutes(30));
        event = Event.builder().id(EVENT_ID).startTime(NOW.plus(Duration.ofDays(7)).atZone(ZoneOffset.UTC)).build();
        ticket = Ticket.builder().id(7L).event(event).seat(Seat.builder().seatCode(SEAT_CODE).build()).build();
    }

    @Test
    void shouldHoldFreeSeatUntilHoldDurationFromDatabaseNow() throws ReservationException {
        // given
        givenEventAndLockedTicket();

        // when
        TicketStatusDTO result = service.hold(REQUEST);

        // then
        Instant expiresAt = NOW.plus(Duration.ofMinutes(30));
        assertEquals(TicketStatusDTO.held(expiresAt.toEpochMilli()), result);
        assertEquals(CALLER, ticket.getHoldCaller());
        assertEquals(TX, ticket.getHoldTxId());
        assertEquals(expiresAt, ticket.getHoldExpiresAt());
        verify(history).record(ticket, REQUEST, TicketAction.HOLD, "held until 2026-12-03T10:30:00Z");
    }

    @Test
    void shouldAnswerOwnHoldWithoutNewHistoryWhenHeldByThisTransaction() throws ReservationException {
        // given
        givenEventAndLockedTicket();
        holdBy(CALLER, TX, NOW.plusSeconds(60));

        // when
        TicketStatusDTO result = service.hold(REQUEST);

        // then
        assertEquals(TicketStatusDTO.held(NOW.plusSeconds(60).toEpochMilli()), result);
        verifyNoInteractions(history);
    }

    @Test
    void shouldAnswerSaleWhenSeatIsAlreadySoldToThisTransaction() throws ReservationException {
        // given
        givenEventAndLockedTicket();
        sellTo(CALLER, TX);

        // when
        TicketStatusDTO result = service.hold(REQUEST);

        // then
        assertEquals(TicketStatusDTO.sold(900L), result);
        verifyNoInteractions(history);
    }

    @Test
    void shouldRejectHoldAndRecordItWhenSeatIsSold() {
        // given
        givenEventAndLockedTicket();
        sellTo(OTHER_CALLER, "tx-old");

        // when
        ReservationException ex = assertThrows(ReservationException.class, () -> service.hold(REQUEST));

        // then
        assertEquals(SEAT_RESERVED, ex.getReservationError());
        verify(history).record(ticket, REQUEST, TicketAction.HOLD_REJECTED, "seat sold");
    }

    @Test
    void shouldRejectHoldWhenAnotherCallerHoldsTheSeatWithEqualTransactionId() {
        // given
        givenEventAndLockedTicket();
        holdBy(OTHER_CALLER, TX, NOW.plusSeconds(60));

        // when
        ReservationException ex = assertThrows(ReservationException.class, () -> service.hold(REQUEST));

        // then
        assertEquals(SEAT_RESERVED, ex.getReservationError());
        assertEquals(OTHER_CALLER, ticket.getHoldCaller());
        verify(history).record(ticket, REQUEST, TicketAction.HOLD_REJECTED, "seat held by another transaction");
    }

    @Test
    void shouldRejectHoldWhenEventIsUnknown() {
        // given
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.empty());

        // when
        ReservationException ex = assertThrows(ReservationException.class, () -> service.hold(REQUEST));

        // then
        assertEquals(INVALID_EVENT_ID, ex.getReservationError());
        verifyNoInteractions(ticketRepository, history);
    }

    @Test
    void shouldRejectHoldWhenEventStarted() {
        // given
        event.setStartTime(NOW.atZone(ZoneOffset.UTC));
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));
        when(clock.now()).thenReturn(NOW);
        when(ticketRepository.lockByEventIdAndSeatCode(EVENT_ID, SEAT_CODE)).thenReturn(Optional.empty());

        // when
        ReservationException ex = assertThrows(ReservationException.class, () -> service.hold(REQUEST));

        // then
        assertEquals(EVENT_ALREADY_FINISHED, ex.getReservationError());
        verifyNoInteractions(history);
    }

    @Test
    void shouldRejectHoldWhenSeatIsUnknown() {
        // given
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));
        when(clock.now()).thenReturn(NOW);
        when(ticketRepository.lockByEventIdAndSeatCode(EVENT_ID, SEAT_CODE)).thenReturn(Optional.empty());

        // when
        ReservationException ex = assertThrows(ReservationException.class, () -> service.hold(REQUEST));

        // then
        assertEquals(INVALID_SEAT_ID, ex.getReservationError());
        verifyNoInteractions(history);
    }

    @Test
    void shouldSellOwnHoldBeforeItsExpiry() throws ReservationException {
        // given
        givenLockedTicketForSale();
        holdBy(CALLER, TX, NOW.plusSeconds(1));

        // when
        TicketStatusDTO result = service.confirm(REQUEST);

        // then
        assertSold(result, "sold");
    }

    @Test
    void shouldSellOwnHoldAfterItsExpiryBeforeTheJobClearedIt() throws ReservationException {
        // given
        givenLockedTicketForSale();
        holdBy(CALLER, TX, NOW);

        // when
        TicketStatusDTO result = service.confirm(REQUEST);

        // then
        assertSold(result, "sold after hold expiry");
    }

    @Test
    void shouldSellOwnHoldAlsoAfterTheEventStarted() throws ReservationException {
        // given
        event.setStartTime(NOW.minusSeconds(60).atZone(ZoneOffset.UTC));
        givenLockedTicketForSale();
        holdBy(CALLER, TX, NOW.plusSeconds(60));

        // when
        TicketStatusDTO result = service.confirm(REQUEST);

        // then
        assertSold(result, "sold");
    }

    @Test
    void shouldSellFreeSeatBeforeTheEventStarted() throws ReservationException {
        // given
        givenLockedTicketForSale();

        // when
        TicketStatusDTO result = service.confirm(REQUEST);

        // then
        assertSold(result, "sold from free seat");
    }

    @Test
    void shouldAnswerSaleWithoutHistoryWhenAlreadySoldToThisTransaction() throws ReservationException {
        // given
        when(ticketRepository.lockByEventIdAndSeatCode(EVENT_ID, SEAT_CODE)).thenReturn(Optional.of(ticket));
        sellTo(CALLER, TX);

        // when
        TicketStatusDTO result = service.confirm(REQUEST);

        // then
        assertEquals(TicketStatusDTO.sold(900L), result);
        verifyNoInteractions(history, reservationIdGenerator, clock);
    }

    @Test
    void shouldRejectConfirmWhenSoldToAnotherTransaction() {
        // given
        givenLockedTicketForConfirm();
        sellTo(CALLER, "tx-old");

        // then
        assertConfirmRejected(SEAT_RESERVED, "seat sold to another transaction");
    }

    @Test
    void shouldRejectConfirmWhenAnotherCallerHoldsTheSeatWithEqualTransactionId() {
        // given
        givenLockedTicketForConfirm();
        holdBy(OTHER_CALLER, TX, NOW.plusSeconds(60));

        // then
        assertConfirmRejected(SEAT_RESERVED, "seat held by another transaction");
        assertEquals(OTHER_CALLER, ticket.getHoldCaller());
    }

    @Test
    void shouldRejectConfirmOfFreeSeatWhenEventStarted() {
        // given
        event.setStartTime(NOW.atZone(ZoneOffset.UTC));
        givenLockedTicketForConfirm();

        // then
        assertConfirmRejected(EVENT_ALREADY_FINISHED, "event started");
    }

    @Test
    void shouldRejectConfirmWhenSeatIsUnknown() {
        // given
        when(ticketRepository.lockByEventIdAndSeatCode(EVENT_ID, SEAT_CODE)).thenReturn(Optional.empty());
        when(eventRepository.existsById(EVENT_ID)).thenReturn(true, false);

        // when
        ReservationException unknownSeat = assertThrows(ReservationException.class, () -> service.confirm(REQUEST));
        ReservationException unknownEvent = assertThrows(ReservationException.class, () -> service.confirm(REQUEST));

        // then
        assertEquals(INVALID_SEAT_ID, unknownSeat.getReservationError());
        assertEquals(INVALID_EVENT_ID, unknownEvent.getReservationError());
        verifyNoInteractions(history);
    }

    @Test
    void shouldReleaseOwnHoldWithTheCallersReasonWhenCancelling() throws ReservationException {
        // given
        when(ticketRepository.lockByEventIdAndSeatCode(EVENT_ID, SEAT_CODE)).thenReturn(Optional.of(ticket));
        holdBy(CALLER, TX, NOW.plusSeconds(60));

        // when
        TicketStatusDTO result = service.cancel(REQUEST, "payment rejected 10101");

        // then
        assertEquals(TicketStatusDTO.of(TicketStatus.FREE), result);
        assertNull(ticket.getHoldTxId());
        assertNull(ticket.getHoldCaller());
        assertNull(ticket.getHoldExpiresAt());
        verify(history).record(ticket, REQUEST, TicketAction.CANCEL, "payment rejected 10101");
    }

    @Test
    void shouldRefuseCancelWhenSeatIsSoldToThisTransaction() {
        // given
        when(ticketRepository.lockByEventIdAndSeatCode(EVENT_ID, SEAT_CODE)).thenReturn(Optional.of(ticket));
        sellTo(CALLER, TX);

        // when
        ReservationException ex = assertThrows(ReservationException.class, () -> service.cancel(REQUEST, "reason"));

        // then
        assertEquals(SOLD_SEAT_NOT_CANCELLABLE, ex.getReservationError());
        verifyNoInteractions(history);
    }

    @Test
    void shouldAnswerNothingToCancelWithoutHistoryWhenNothingBelongsToThisTransaction() throws ReservationException {
        // given
        Ticket otherHold = Ticket.builder().holdCaller(OTHER_CALLER).holdTxId(TX).holdExpiresAt(NOW).build();
        Ticket otherSale = Ticket.builder().soldCaller(OTHER_CALLER).soldTxId(TX).reservationId(1L).build();
        when(ticketRepository.lockByEventIdAndSeatCode(EVENT_ID, SEAT_CODE))
                .thenReturn(Optional.empty(), Optional.of(ticket), Optional.of(otherHold), Optional.of(otherSale));

        // when
        List<TicketStatusDTO> results = List.of(service.cancel(REQUEST, "r"), service.cancel(REQUEST, "r"),
                                                service.cancel(REQUEST, "r"), service.cancel(REQUEST, "r"));

        // then
        results.forEach(result -> assertEquals(TicketStatusDTO.of(TicketStatus.NOTHING_TO_CANCEL), result));
        assertEquals(TX, otherHold.getHoldTxId());
        verifyNoInteractions(history);
    }

    @Test
    void shouldClearExpiredHoldsAndRecordThemAsTheExpiryJob() {
        // given
        holdBy(CALLER, TX, NOW);
        when(ticketRepository.lockExpiredHolds(100)).thenReturn(List.of(7L));
        when(ticketRepository.findAllById(List.of(7L))).thenReturn(List.of(ticket));

        // when
        int cleared = service.expireBatch(100);

        // then
        assertEquals(1, cleared);
        assertNull(ticket.getHoldTxId());
        verify(history).record(ticket, new TicketRequest(EVENT_ID, SEAT_CODE, SeatHoldService.EXPIRY_JOB, TX),
                               TicketAction.EXPIRE, "hold expired at 2026-12-03T10:00:00Z");
    }

    private void givenEventAndLockedTicket() {
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));
        when(clock.now()).thenReturn(NOW);
        when(ticketRepository.lockByEventIdAndSeatCode(EVENT_ID, SEAT_CODE)).thenReturn(Optional.of(ticket));
    }

    private void givenLockedTicketForConfirm() {
        when(clock.now()).thenReturn(NOW);
        when(ticketRepository.lockByEventIdAndSeatCode(EVENT_ID, SEAT_CODE)).thenReturn(Optional.of(ticket));
    }

    private void givenLockedTicketForSale() {
        givenLockedTicketForConfirm();
        when(reservationIdGenerator.next()).thenReturn(4242L);
    }

    private void holdBy(String caller, String transactionId, Instant expiresAt) {
        ticket.setHoldCaller(caller);
        ticket.setHoldTxId(transactionId);
        ticket.setHoldExpiresAt(expiresAt);
    }

    private void sellTo(String caller, String transactionId) {
        ticket.setSoldCaller(caller);
        ticket.setSoldTxId(transactionId);
        ticket.setReservationId(900L);
    }

    private void assertSold(TicketStatusDTO result, String reason) {
        assertEquals(TicketStatusDTO.sold(4242L), result);
        assertEquals(CALLER, ticket.getSoldCaller());
        assertEquals(TX, ticket.getSoldTxId());
        assertNull(ticket.getHoldTxId());
        verify(history).record(ticket, REQUEST, TicketAction.CONFIRM, reason);
    }

    private void assertConfirmRejected(ReservationError error, String reason) {
        ReservationException ex = assertThrows(ReservationException.class, () -> service.confirm(REQUEST));
        assertEquals(error, ex.getReservationError());
        verify(history).record(ticket, REQUEST, TicketAction.CONFIRM_REJECTED, reason);
        verify(reservationIdGenerator, never()).next();
        verify(history, never()).record(any(), any(), eq(TicketAction.CONFIRM), any());
    }
}
