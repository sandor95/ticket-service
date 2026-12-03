package hu.otp.ticket.service.ticket.api.reservation;

import java.time.Instant;
import java.time.format.DateTimeFormatter;

public final class ReservationReasons {

    public static final String REQUEST_ACCEPTED = "request accepted";

    public static final String PAYMENT_ACCEPTED = "payment accepted";

    public static final String PAYMENT_FOUND_PAID = "payment found paid";

    public static final String PAYMENT_VOIDED = "payment voided";

    public static final String HOLD_OUTCOME_UNKNOWN = "hold outcome unknown";

    public static final String SEAT_RELEASED = "seat released";

    public static final String NOTHING_TO_RELEASE = "nothing to release";

    public static final String PAYMENT_REFUNDED = "payment refunded";

    // NOTE: the old flow's reason until it is replaced by the hold, pay, confirm flow (P3b)
    public static final String RESERVED_WITHOUT_HOLD = "reserved without hold";

    private ReservationReasons() {
    }

    public static String seatHeldUntil(Instant holdExpiresAt) {
        return "seat held until " + DateTimeFormatter.ISO_INSTANT.format(holdExpiresAt);
    }

    public static String holdRejected(int partnerCode) {
        return "hold rejected " + partnerCode;
    }

    public static String saleConfirmed(long partnerReservationId) {
        return "sale confirmed " + partnerReservationId;
    }

    public static String paymentRejected(int coreCode) {
        return "payment rejected " + coreCode;
    }

    public static String confirmRejected(int partnerCode) {
        return "confirm rejected " + partnerCode;
    }
}
