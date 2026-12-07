package hu.otp.ticket.service.ticket.api.reservation.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ReservationDTOTest {

    @Test
    void shouldNotPrintTheUserTokenInToString() {
        ReservationDTO dto = ReservationDTO.builder().userId(7L).seatCode("S1").token("secret-user-token").build();

        String text = dto.toString();

        assertFalse(text.contains("secret-user-token"));
        assertTrue(text.contains("userId=7"));
    }

    @ParameterizedTest
    @CsvSource({"4590.0000,4590", "1999.5000,1999.5"})
    void shouldPrintTheAmountWithoutDatabaseScaleInToString(String stored, String printed) {
        ReservationDTO dto = ReservationDTO.builder().seatCode("S1").amount(new BigDecimal(stored)).currency("HUF").build();

        String text = dto.toString();

        assertTrue(text.contains("seatCode=S1, amount=" + printed + ", currency=HUF"), text);
    }

    @Test
    void shouldPrintMissingAmountInToString() {
        assertTrue(ReservationDTO.builder().build().toString().contains("amount=null"));
        BigDecimal stored = new BigDecimal("4590.0000");
        assertEquals(stored, ReservationDTO.builder().amount(stored).build().getAmount());
    }
}
