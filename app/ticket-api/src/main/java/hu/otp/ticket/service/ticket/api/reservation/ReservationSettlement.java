package hu.otp.ticket.service.ticket.api.reservation;

import static hu.otp.ticket.service.ticket.api.TicketApiApplication.APP_NAME;

import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalType;
import hu.otp.ticket.service.partner.client.model.TicketStatusDTO.StatusEnum;
import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.model.ReservationStatus;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationConflictException;
import hu.otp.ticket.service.ticket.api.reservation.model.RemoteOutcome;
import hu.otp.ticket.service.ticket.api.reservation.remote.PaymentGateway;
import hu.otp.ticket.service.ticket.api.reservation.remote.SeatGateway;
import hu.otp.ticket.service.util.Util;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// NOTE: steps 7 (cancel) and 8 (refund) of plan section 4; the request flow and the reconciler both use them.
// Their outcome never changes a client answer; a row they cannot settle stays for the reconciler.
@Slf4j
@RequiredArgsConstructor
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Service
public class ReservationSettlement {

    private static final String SOLD_SEAT_NOT_CANCELLABLE =
            "the partner refused to cancel a seat sold to this transaction (90011)";

    private final SeatGateway seatGateway;

    private final PaymentGateway paymentGateway;

    private final ReservationTransitionService transitions;

    private final JournalService journalService;

    // NOTE: true when this call settled the row
    public boolean cancel(Reservation reservation, String reason) {
        RemoteOutcome<StatusEnum> outcome = seatGateway.cancel(reservation, reason);
        return switch (outcome.kind()) {
            case SUCCESS -> settle(reservation, ReservationStatus.CANCELLED, outcome.value() == StatusEnum.FREE
                    ? ReservationReasons.SEAT_RELEASED : ReservationReasons.NOTHING_TO_RELEASE);
            case REJECTED -> reportInconsistency(reservation, SOLD_SEAT_NOT_CANCELLABLE);
            default -> {
                log.warn("Cancel of {} has no outcome; the row stays CANCELLING", reservation.getTransactionId());
                yield false;
            }
        };
    }

    // NOTE: true when this call settled the row
    public boolean refund(Reservation reservation) {
        RemoteOutcome<Boolean> outcome = paymentGateway.refund(reservation);
        return switch (outcome.kind()) {
            case SUCCESS -> settle(reservation, ReservationStatus.REFUNDED, ReservationReasons.PAYMENT_REFUNDED);
            case REJECTED -> reportInconsistency(reservation, "core-api refused the refund (" + outcome.errorCode() + ")");
            default -> {
                log.warn("Refund of {} has no outcome; the row stays REFUND_PENDING", reservation.getTransactionId());
                yield false;
            }
        };
    }

    private boolean settle(Reservation reservation, ReservationStatus target, String reason) {
        try {
            transitions.move(reservation, target, reason);
            return true;
        } catch (ReservationConflictException ex) {
            log.warn("Reservation {} was settled by another writer", reservation.getTransactionId());
            return false;
        }
    }

    // NOTE: data that only a manual change can produce waits for an operator (plan section 6)
    private boolean reportInconsistency(Reservation reservation, String problem) {
        String content = "Reservation " + reservation.getTransactionId() + " stays " + reservation.getStatus()
                         + " for an operator: " + problem;
        log.error(content);
        journalService.save(Journal.builder()
                                   .application(APP_NAME)
                                   .type(JournalType.ERROR)
                                   .timestamp(Util.sysdate())
                                   .user(String.valueOf(reservation.getUserId()))
                                   .content(content)
                                   .build());
        return false;
    }
}
