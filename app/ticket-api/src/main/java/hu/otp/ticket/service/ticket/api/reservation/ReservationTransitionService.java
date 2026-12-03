package hu.otp.ticket.service.ticket.api.reservation;

import static hu.otp.ticket.service.ticket.api.model.ReservationStatus.CONFIRMED;
import static hu.otp.ticket.service.ticket.api.model.ReservationStatus.PENDING;

import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.model.ReservationHistory;
import hu.otp.ticket.service.ticket.api.model.ReservationStatus;
import hu.otp.ticket.service.ticket.api.persistentlayer.ReservationHistoryRepository;
import hu.otp.ticket.service.ticket.api.persistentlayer.ReservationRepository;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationConflictException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

// NOTE: every status change and its history row commit together; a caller outside a transaction gets one short
// transaction per change, so no transaction spans a remote call (I7)
@Slf4j
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
@Service
public class ReservationTransitionService {

    private final ReservationRepository reservationRepository;

    private final ReservationHistoryRepository historyRepository;

    // IMPORTANT: call it without an outer transaction; a UQ_EVENT_SEAT violation marks a joined transaction rollback-only
    public Reservation accept(Reservation reservation) {
        return insert(reservation, PENDING, ReservationReasons.REQUEST_ACCEPTED);
    }

    // NOTE: the old flow stores a row only after the partner sale and the payment succeeded (until P3b)
    public Reservation confirmWithoutHold(Reservation reservation) {
        return insert(reservation, CONFIRMED, ReservationReasons.RESERVED_WITHOUT_HOLD);
    }

    // NOTE: the caller sets the values the target status stores (hold expiry, partner reservation id) before the call;
    // the row moves only from the status and version it was read with, otherwise another writer owns it
    public void move(Reservation reservation, ReservationStatus target, String reason) {
        ReservationStatus source = reservation.getStatus();
        if (!source.canMoveTo(target)) {
            throw new IllegalStateException("Reservation " + reservation.getTransactionId() + " cannot move from "
                                            + source + " to " + target);
        }
        int changed = target.deletesReservation()
                ? reservationRepository.deleteAtReadVersion(reservation)
                : reservationRepository.moveFromReadVersion(reservation, target);
        if (changed == 0) {
            log.warn("Reservation {} left {} at version {} before this writer", reservation.getTransactionId(), source,
                     reservation.getVersion());
            throw new ReservationConflictException(reservation.getTransactionId());
        }
        record(reservation, source, target, reason);
        reservation.setStatus(target);
        reservation.setVersion(reservation.getVersion() + 1);
    }

    private Reservation insert(Reservation reservation, ReservationStatus status, String reason) {
        reservation.setStatus(status);
        Reservation saved = reservationRepository.save(reservation);
        record(saved, null, status, reason);
        return saved;
    }

    private void record(Reservation reservation, ReservationStatus source, ReservationStatus target, String reason) {
        historyRepository.save(ReservationHistory.builder()
                                                 .transactionId(reservation.getTransactionId())
                                                 .eventId(reservation.getEventId())
                                                 .seatCode(reservation.getSeatCode())
                                                 .userId(reservation.getUserId())
                                                 .fromStatus(source)
                                                 .toStatus(target)
                                                 .reason(reason)
                                                 .build());
        log.info("Reservation {} moved from {} to {}: {}", reservation.getTransactionId(), source, target, reason);
    }
}
