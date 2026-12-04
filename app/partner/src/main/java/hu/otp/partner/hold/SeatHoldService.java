package hu.otp.partner.hold;

import static hu.otp.partner.reservation.exception.ReservationError.*;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

import hu.otp.partner.common.model.Event;
import hu.otp.partner.common.model.Ticket;
import hu.otp.partner.common.model.TicketAction;
import hu.otp.partner.hold.model.TicketRequest;
import hu.otp.partner.hold.model.TicketStatus;
import hu.otp.partner.hold.model.TicketStatusDTO;
import hu.otp.partner.persistentlayer.DatabaseClock;
import hu.otp.partner.persistentlayer.EventRepository;
import hu.otp.partner.persistentlayer.TicketRepository;
import hu.otp.partner.reservation.exception.ReservationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

// NOTE: a rejection is thrown after its history row is written; noRollbackFor keeps that row
@Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class,
               noRollbackFor = ReservationException.class)
@Service
public class SeatHoldService {

    static final String EXPIRY_JOB = "EXPIRY_JOB";

    static final String EVENT_STARTED = "event started";

    private final EventRepository eventRepository;

    private final TicketRepository ticketRepository;

    private final TicketHistoryRecorder history;

    private final DatabaseClock clock;

    private final ReservationIdGenerator reservationIdGenerator;

    private final Duration holdDuration;

    public SeatHoldService(EventRepository eventRepository, TicketRepository ticketRepository, TicketHistoryRecorder history,
                           DatabaseClock clock, ReservationIdGenerator reservationIdGenerator,
                           @Value("${partner.hold-duration:PT30M}") Duration holdDuration) {
        this.eventRepository = eventRepository;
        this.ticketRepository = ticketRepository;
        this.history = history;
        this.clock = clock;
        this.reservationIdGenerator = reservationIdGenerator;
        this.holdDuration = holdDuration;
    }

    public TicketStatusDTO hold(TicketRequest request) throws ReservationException {
        Event event = eventRepository.findById(request.eventId()).orElseThrow(() -> new ReservationException(INVALID_EVENT_ID));
        Optional<Ticket> locked = ticketRepository.lockByEventIdAndSeatCode(request.eventId(), request.seatCode());
        // NOTE: the clock is read after the row lock, so a wait for the lock never shortens the hold
        Instant now = clock.now();
        if (!event.getStartTime().toInstant().isAfter(now)) {
            throw new ReservationException(EVENT_ALREADY_FINISHED);
        }
        Ticket ticket = locked.orElseThrow(() -> new ReservationException(INVALID_SEAT_ID));
        if (ticket.isSoldTo(request.caller(), request.transactionId())) {
            return TicketStatusDTO.sold(ticket.getReservationId());
        }
        if (!ticket.isHeldBy(request.caller(), request.transactionId())) {
            rejectHoldOfTakenSeat(ticket, request);
            takeHold(ticket, request, now);
        }
        return TicketStatusDTO.held(ticket.getHoldExpiresAt().toEpochMilli());
    }

    private void takeHold(Ticket ticket, TicketRequest request, Instant now) {
        ticket.setHoldCaller(request.caller());
        ticket.setHoldTxId(request.transactionId());
        ticket.setHoldExpiresAt(now.plus(holdDuration));
        history.record(ticket, request, TicketAction.HOLD, "held until " + format(ticket.getHoldExpiresAt()));
    }

    private void rejectHoldOfTakenSeat(Ticket ticket, TicketRequest request) throws ReservationException {
        if (ticket.isSold() || ticket.isHeld()) {
            history.record(ticket, request, TicketAction.HOLD_REJECTED,
                           ticket.isSold() ? "seat sold" : "seat held by another transaction");
            throw new ReservationException(SEAT_RESERVED);
        }
    }

    public TicketStatusDTO confirm(TicketRequest request) throws ReservationException {
        Ticket ticket = lockForConfirm(request);
        if (ticket.isSoldTo(request.caller(), request.transactionId())) {
            return TicketStatusDTO.sold(ticket.getReservationId());
        }
        Instant now = clock.now();
        Optional<String> rejection = confirmRejection(ticket, request, now);
        if (rejection.isPresent()) {
            history.record(ticket, request, TicketAction.CONFIRM_REJECTED, rejection.get());
            throw new ReservationException(EVENT_STARTED.equals(rejection.get()) ? EVENT_ALREADY_FINISHED : SEAT_RESERVED);
        }
        sell(ticket, request, saleReason(ticket, request, now));
        return TicketStatusDTO.sold(ticket.getReservationId());
    }

    private void sell(Ticket ticket, TicketRequest request, String reason) {
        ticket.clearHold();
        ticket.setSoldCaller(request.caller());
        ticket.setSoldTxId(request.transactionId());
        ticket.setReservationId(reservationIdGenerator.next());
        history.record(ticket, request, TicketAction.CONFIRM, reason);
    }

    private Ticket lockForConfirm(TicketRequest request) throws ReservationException {
        Optional<Ticket> ticket = ticketRepository.lockByEventIdAndSeatCode(request.eventId(), request.seatCode());
        if (ticket.isEmpty()) {
            throw new ReservationException(eventRepository.existsById(request.eventId()) ? INVALID_SEAT_ID : INVALID_EVENT_ID);
        }
        return ticket.get();
    }

    private Optional<String> confirmRejection(Ticket ticket, TicketRequest request, Instant now) {
        if (ticket.isSold()) {
            return Optional.of("seat sold to another transaction");
        }
        if (ticket.isHeldBy(request.caller(), request.transactionId())) {
            return Optional.empty();
        }
        if (ticket.isHeld()) {
            return Optional.of("seat held by another transaction");
        }
        if (!ticket.getEvent().getStartTime().toInstant().isAfter(now)) {
            return Optional.of(EVENT_STARTED);
        }
        return Optional.empty();
    }

    private String saleReason(Ticket ticket, TicketRequest request, Instant now) {
        if (!ticket.isHeldBy(request.caller(), request.transactionId())) {
            return "sold from free seat";
        }
        return now.isBefore(ticket.getHoldExpiresAt()) ? "sold" : "sold after hold expiry";
    }

    public TicketStatusDTO cancel(TicketRequest request, String reason) throws ReservationException {
        Optional<Ticket> ticket = ticketRepository.lockByEventIdAndSeatCode(request.eventId(), request.seatCode());
        if (ticket.isEmpty()) {
            return TicketStatusDTO.of(TicketStatus.NOTHING_TO_CANCEL);
        }
        if (ticket.get().isSoldTo(request.caller(), request.transactionId())) {
            throw new ReservationException(SOLD_SEAT_NOT_CANCELLABLE);
        }
        if (!ticket.get().isHeldBy(request.caller(), request.transactionId())) {
            return TicketStatusDTO.of(TicketStatus.NOTHING_TO_CANCEL);
        }
        ticket.get().clearHold();
        history.record(ticket.get(), request, TicketAction.CANCEL, reason);
        return TicketStatusDTO.of(TicketStatus.FREE);
    }

    public int expireBatch(int batchSize) {
        List<Long> ids = ticketRepository.lockExpiredHolds(batchSize);
        for (Ticket ticket : ticketRepository.findAllById(ids)) {
            TicketRequest job = new TicketRequest(ticket.getEvent().getId(), ticket.getSeat().getSeatCode(), EXPIRY_JOB,
                                                  ticket.getHoldTxId());
            history.record(ticket, job, TicketAction.EXPIRE, "hold expired at " + format(ticket.getHoldExpiresAt()));
            ticket.clearHold();
        }
        return ids.size();
    }

    private static String format(Instant time) {
        return DateTimeFormatter.ISO_INSTANT.format(time);
    }
}
