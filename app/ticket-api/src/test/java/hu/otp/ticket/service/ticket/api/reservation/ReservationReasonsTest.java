package hu.otp.ticket.service.ticket.api.reservation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class ReservationReasonsTest {

    @Test
    void shouldWriteTheHoldExpiryInIsoFormat() {
        Instant holdExpiresAt = Instant.parse("2026-12-03T10:15:30Z");

        assertEquals("seat held until 2026-12-03T10:15:30Z", ReservationReasons.seatHeldUntil(holdExpiresAt));
    }

    @Test
    void shouldAppendTheRemoteCodeOrIdToTheReason() {
        assertEquals("hold rejected 90010", ReservationReasons.holdRejected(90010));
        assertEquals("sale confirmed 123", ReservationReasons.saleConfirmed(123L));
        assertEquals("payment rejected 10101", ReservationReasons.paymentRejected(10101));
        assertEquals("confirm rejected 90090", ReservationReasons.confirmRejected(90090));
    }
}
