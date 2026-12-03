package hu.otp.ticket.service.ticket.api.reservation.remote;

import java.time.Instant;
import java.util.Map;
import java.util.Set;

import hu.otp.ticket.service.partner.client.PartnerClient;
import hu.otp.ticket.service.partner.client.model.TicketStatusDTO;
import hu.otp.ticket.service.partner.client.model.TicketStatusDTO.StatusEnum;
import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.reservation.model.RemoteOutcome;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Component
public class SeatGateway {

    private static final Map<Integer, Set<Integer>> HOLD_REJECTIONS = Map.of(422, Set.of(90001, 90002, 90010, 90090));

    private static final Map<Integer, Set<Integer>> CONFIRM_REJECTIONS = Map.of(422, Set.of(90010, 90090));

    private static final Map<Integer, Set<Integer>> CANCEL_REJECTIONS = Map.of(409, Set.of(90011));

    private final PartnerClient partnerClient;

    public RemoteOutcome<Instant> hold(Reservation reservation) {
        return RemoteCall.classify("Partner hold of " + reservation.getTransactionId(),
                                   () -> held(partnerClient.holdSeat(eventId(reservation), reservation.getSeatCode(),
                                                                     reservation.getTransactionId())),
                                   HOLD_REJECTIONS);
    }

    public RemoteOutcome<Long> confirm(Reservation reservation) {
        return RemoteCall.classify("Partner confirm of " + reservation.getTransactionId(),
                                   () -> sold(partnerClient.confirmSeat(eventId(reservation), reservation.getSeatCode(),
                                                                        reservation.getTransactionId())),
                                   CONFIRM_REJECTIONS);
    }

    public RemoteOutcome<StatusEnum> cancel(Reservation reservation, String reason) {
        return RemoteCall.classify("Partner cancel of " + reservation.getTransactionId(),
                                   () -> released(partnerClient.cancelSeat(eventId(reservation), reservation.getSeatCode(),
                                                                           reservation.getTransactionId(), reason)),
                                   CANCEL_REJECTIONS);
    }

    // NOTE: a SOLD answer to a hold cannot belong to a new transaction id, so it is unknown (plan section 3.3)
    private static RemoteOutcome<Instant> held(TicketStatusDTO answer) {
        if (answer != null && answer.getStatus() == StatusEnum.HELD && answer.getHoldExpiresAt() != null) {
            return RemoteOutcome.success(Instant.ofEpochMilli(answer.getHoldExpiresAt()));
        }
        return RemoteOutcome.unknown();
    }

    private static RemoteOutcome<Long> sold(TicketStatusDTO answer) {
        if (answer != null && answer.getStatus() == StatusEnum.SOLD && answer.getReservationId() != null) {
            return RemoteOutcome.success(answer.getReservationId());
        }
        return RemoteOutcome.unknown();
    }

    private static RemoteOutcome<StatusEnum> released(TicketStatusDTO answer) {
        if (answer != null && (answer.getStatus() == StatusEnum.FREE || answer.getStatus() == StatusEnum.NOTHING_TO_CANCEL)) {
            return RemoteOutcome.success(answer.getStatus());
        }
        return RemoteOutcome.unknown();
    }

    private static String eventId(Reservation reservation) {
        return reservation.getEventId().toString();
    }
}
