package hu.otp.ticket.service.ticket.api.reservation;

import static hu.otp.ticket.service.ticket.api.model.ReservationStatus.*;
import static hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError.*;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;

import hu.otp.ticket.service.model.Currency;
import hu.otp.ticket.service.partner.client.model.EventDTO;
import hu.otp.ticket.service.partner.client.model.EventDetailsDTO;
import hu.otp.ticket.service.partner.client.model.SeatDTO;
import hu.otp.ticket.service.ticket.api.exception.PartnerRejectedException;
import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.model.ReservationLock;
import hu.otp.ticket.service.ticket.api.persistentlayer.DatabaseClock;
import hu.otp.ticket.service.ticket.api.persistentlayer.UniqueKeys;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationConflictException;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationException;
import hu.otp.ticket.service.ticket.api.reservation.model.RemoteOutcome;
import hu.otp.ticket.service.ticket.api.reservation.model.ReservationDTO;
import hu.otp.ticket.service.ticket.api.reservation.remote.PaymentGateway;
import hu.otp.ticket.service.ticket.api.reservation.remote.SeatGateway;
import hu.otp.ticket.service.util.MoneyRules;
import hu.otp.ticket.service.util.Util;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.EnumUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// IMPORTANT: no transaction spans a remote call (I7); every write runs in its own short transaction
// (lock service, transition service), so this class runs without one
@Slf4j
@RequiredArgsConstructor
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Service
public class ReservationServiceImpl implements ReservationService {

    private final PartnerGateway partnerGateway;

    private final SeatGateway seatGateway;

    private final PaymentGateway paymentGateway;

    private final ReservationLockService lockService;

    private final ReservationTransitionService transitions;

    private final ReservationSettlement settlement;

    private final RepeatedRequestAnswer repeatedRequestAnswer;

    private final DatabaseClock clock;

    private final ReservationMapper reservationMapper;

    // NOTE: step 1 pre-check; nothing is stored yet, so its answers carry no transaction id. The seat's reserved
    // flag is not checked: the hold decides (plan section 4)
    @Override
    public void checkSeatAvailable(ReservationDTO dto) throws ReservationException {
        log.debug("Checking {} seat is available for event: {}", dto.getSeatCode(), dto.getEventId());
        try {
            checkEvent(dto);
            // NOTE: T-17: an answer without success is no definite rejection; the partner's own 404 is
            EventDetailsDTO eventDetails = partnerGateway.getEvent(dto.getEventId())
                                                         .orElseThrow(() -> new ReservationException(
                                                                 PARTNER_NOT_AVAILABLE, null));
            readSeatPrice(eventDetails, dto);
        } catch (PartnerRejectedException ex) {
            throw new ReservationException(ex.getError(), null);
        }
    }

    private void readSeatPrice(EventDetailsDTO eventDetails, ReservationDTO dto) throws ReservationException {
        List<SeatDTO> seats = eventDetails.getSeats() == null ? List.of() : eventDetails.getSeats();
        SeatDTO seat = seats.stream()
                            .filter(seatDTO -> StringUtils.equalsIgnoreCase(seatDTO.getId(), dto.getSeatCode()))
                            .findFirst()
                            .orElseThrow(() -> new ReservationException(SEAT_NOT_EXISTS, null));
        checkSeatPrice(seat);
        dto.setAmount(MoneyRules.normalize(seat.getPrice()));
        dto.setCurrency(seat.getCurrency());
    }

    // NOTE: ADR-0012. An unusable partner price is a partner failure, answered before the lock and the hold
    private static void checkSeatPrice(SeatDTO seat) throws ReservationException {
        Currency currency = EnumUtils.getEnum(Currency.class, seat.getCurrency());
        if (!MoneyRules.isValidAmount(seat.getPrice(), currency)) {
            log.warn("Unusable partner price {} {} for seat {}", seat.getPrice(), seat.getCurrency(), seat.getId());
            throw new ReservationException(PARTNER_NOT_AVAILABLE, null);
        }
    }

    private void checkEvent(ReservationDTO dto) throws ReservationException {
        List<EventDTO> events = partnerGateway.getAllEvents()
                                              .orElseThrow(() -> new ReservationException(PARTNER_NOT_AVAILABLE, null));
        EventDTO eventDTO = events.stream()
                                  .filter(event -> Objects.equals(event.getEventId(), dto.getEventId()))
                                  .findFirst()
                                  .orElseThrow(() -> new ReservationException(EVENT_NOT_EXISTS, null));
        ZonedDateTime eventStart = Util.parseFromUtc(eventDTO.getStartTimeStamp());
        if (!eventStart.toInstant().isAfter(clock.now())) {
            throw new ReservationException(EVENT_STARTED, null);
        }
        dto.setEventName(eventDTO.getTitle());
        dto.setStartTime(eventStart);
        dto.setEndTime(eventDTO.getEndTimeStamp() == null ? null : Util.parseFromUtc(eventDTO.getEndTimeStamp()));
    }

    // NOTE: steps 2 to 9 of plan section 4; the own lock is released whatever the outcome (step 9)
    @Override
    public Reservation reserve(ReservationDTO dto) throws ReservationException {
        log.info("Seat purchase started for eventId: {}, userId: {}, transaction: {}",
                 dto.getEventId(), dto.getUserId(), dto.getTransactionId());
        ReservationLock lock = takeLock(dto);
        try {
            return purchase(dto);
        } finally {
            release(lock);
        }
    }

    // NOTE: T-20: a failed release never replaces the decided answer. The lock stays until the reconciler removes it
    // as stale (RECONCILER_MIN_AGE); until then the same user's purchases at the event answer 409 20012
    private void release(ReservationLock lock) {
        try {
            lockService.unlock(lock);
        } catch (RuntimeException ex) {
            log.error("Purchase lock {} was not released; the reconciler removes it as stale", lock.getTransactionId(), ex);
        }
    }

    private ReservationLock takeLock(ReservationDTO dto) throws ReservationException {
        try {
            return lockService.lock(dto.getEventId(), dto.getUserId(), dto.getTransactionId());
        } catch (DataIntegrityViolationException ex) {
            if (!UniqueKeys.isViolated(ex, UniqueKeys.EVENT_USER)) {
                log.error("Purchase lock of user {} at event {} was not stored", dto.getUserId(), dto.getEventId(), ex);
                throw ex;
            }
            log.info("User {} already purchases at event {}", dto.getUserId(), dto.getEventId());
            throw new ReservationException(PURCHASE_IN_PROGRESS, null);
        }
    }

    private Reservation purchase(ReservationDTO dto) throws ReservationException {
        Reservation reservation;
        try {
            reservation = transitions.accept(reservationMapper.toPendingReservation(dto));
        } catch (DataIntegrityViolationException ex) {
            if (!UniqueKeys.isViolated(ex, UniqueKeys.EVENT_SEAT)) {
                log.error("Reservation {} was not stored", dto.getTransactionId(), ex);
                throw ex;
            }
            return repeatedRequestAnswer.answer(dto);
        }
        try {
            hold(reservation);
            pay(reservation, dto.getToken());
            return confirm(reservation);
        } catch (ReservationConflictException ex) {
            throw new ReservationException(OUTCOME_PENDING, reservation.getTransactionId());
        }
    }

    private void hold(Reservation reservation) throws ReservationException {
        RemoteOutcome<Instant> outcome = seatGateway.hold(reservation);
        switch (outcome.kind()) {
            case SUCCESS -> {
                reservation.setHoldExpiresAt(outcome.value());
                transitions.move(reservation, HELD, ReservationReasons.seatHeldUntil(outcome.value()));
            }
            case REJECTED -> {
                transitions.move(reservation, FAILED, ReservationReasons.holdRejected(outcome.errorCode()));
                throw failure(ReservationError.getErrorFromPartnerError(outcome.errorCode()), reservation);
            }
            default -> throw failure(PARTNER_NOT_AVAILABLE, reservation);
        }
    }

    private void pay(Reservation reservation, String token) throws ReservationException {
        RemoteOutcome<Boolean> outcome = paymentGateway.pay(reservation, token);
        switch (outcome.kind()) {
            case SUCCESS -> transitions.move(reservation, PAID, ReservationReasons.PAYMENT_ACCEPTED);
            case REJECTED -> {
                String reason = ReservationReasons.paymentRejected(outcome.errorCode());
                transitions.move(reservation, CANCELLING, reason);
                settlement.cancel(reservation, reason);
                throw failure(ReservationError.getErrorFromCoreApiError(outcome.errorCode()), reservation);
            }
            default -> throw failure(OUTCOME_PENDING, reservation);
        }
    }

    private Reservation confirm(Reservation reservation) throws ReservationException {
        RemoteOutcome<Long> outcome = seatGateway.confirm(reservation);
        if (outcome.kind() == RemoteOutcome.Kind.UNKNOWN) {
            throw failure(OUTCOME_PENDING, reservation);
        }
        if (outcome.kind() == RemoteOutcome.Kind.REJECTED) {
            transitions.move(reservation, REFUND_PENDING, ReservationReasons.confirmRejected(outcome.errorCode()));
            settlement.refund(reservation);
            throw failure(ReservationError.getErrorFromPartnerError(outcome.errorCode()), reservation);
        }
        reservation.setPartnerReservationId(outcome.value());
        transitions.move(reservation, CONFIRMED, ReservationReasons.saleConfirmed(outcome.value()));
        log.info("Seat purchase {} confirmed", reservation.getTransactionId());
        return reservation;
    }

    private static ReservationException failure(ReservationError error, Reservation reservation) {
        return new ReservationException(error, reservation.getTransactionId());
    }
}
