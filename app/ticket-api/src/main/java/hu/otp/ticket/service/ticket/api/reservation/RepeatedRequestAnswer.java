package hu.otp.ticket.service.ticket.api.reservation;

import static hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError.*;

import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.persistentlayer.ReservationRepository;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationException;
import hu.otp.ticket.service.ticket.api.reservation.model.ReservationDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

// NOTE: plan section 4 step 3: the seat key exists, so the request answers by the existing row
@Slf4j
@RequiredArgsConstructor
@Component
public class RepeatedRequestAnswer {

    private final ReservationRepository reservationRepository;

    public Reservation answer(ReservationDTO dto) throws ReservationException {
        // NOTE: a row deleted after the failed insert was released meanwhile; the client may retry
        Reservation existing = reservationRepository.findByEventIdAndSeatCode(dto.getEventId(), dto.getSeatCode())
                                                    .orElseThrow(() -> new ReservationException(PURCHASE_IN_PROGRESS, null));
        if (!existing.getUserId().equals(dto.getUserId())) {
            throw new ReservationException(SEAT_RESERVED, null);
        }
        log.info("Request {} repeats purchase {} in status {}", dto.getTransactionId(), existing.getTransactionId(),
                 existing.getStatus());
        return switch (existing.getStatus()) {
            case CONFIRMED -> existing;
            case HELD, PAID -> throw failure(OUTCOME_PENDING, existing);
            case REFUND_PENDING -> throw failure(SEAT_RESERVED, existing);
            default -> throw failure(PURCHASE_IN_PROGRESS, existing);
        };
    }

    private static ReservationException failure(ReservationError error, Reservation existing) {
        return new ReservationException(error, existing.getTransactionId());
    }
}
