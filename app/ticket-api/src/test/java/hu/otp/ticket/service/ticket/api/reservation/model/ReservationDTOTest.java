package hu.otp.ticket.service.ticket.api.reservation.model;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ReservationDTOTest {

    @Test
    void shouldNotPrintTheUserTokenInToString() {
        ReservationDTO dto = ReservationDTO.builder().userId(7L).seatCode("S1").token("secret-user-token").build();

        String text = dto.toString();

        assertFalse(text.contains("secret-user-token"));
        assertTrue(text.contains("userId=7"));
    }
}
