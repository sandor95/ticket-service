package hu.otp.ticket.service.ticket.api.model;

import java.util.Map;
import java.util.Set;

public enum ReservationStatus {

    PENDING,
    HELD,
    PAID,
    CONFIRMED,
    CANCELLING,
    REFUND_PENDING,
    FAILED,
    CANCELLED,
    REFUNDED;

    private static final Map<ReservationStatus, Set<ReservationStatus>> NEXT = Map.of(
            PENDING, Set.of(HELD, FAILED, CANCELLING),
            HELD, Set.of(PAID, CANCELLING),
            PAID, Set.of(CONFIRMED, REFUND_PENDING),
            CANCELLING, Set.of(CANCELLED),
            REFUND_PENDING, Set.of(REFUNDED));

    private static final Set<ReservationStatus> DELETED = Set.of(FAILED, CANCELLED, REFUNDED);

    public boolean canMoveTo(ReservationStatus target) {
        return NEXT.getOrDefault(this, Set.of()).contains(target);
    }

    // NOTE: a terminal failure exists only in the history; its reservation row is deleted
    public boolean deletesReservation() {
        return DELETED.contains(this);
    }
}
