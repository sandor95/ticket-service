package hu.otp.partner.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;

import hu.otp.partner.reservation.ReservationController;
import hu.otp.partner.reservation.ReservationService;
import hu.otp.partner.reservation.ReservationValidator;
import hu.otp.partner.reservation.exception.ReservationError;
import hu.otp.partner.reservation.exception.ReservationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = ReservationController.class)
@Import(ReservationValidator.class)
class ReservationContractTest {

    private static final String RESERVE_PATH = "/reserve/event/{eventId}/seat/{seatId}";

    private static final Long EVENT_ID = 1L;

    private static final String SEAT_CODE = "S2";

    private static final Long RESERVATION_ID = 42L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ReservationService reservationService;

    @Test
    void shouldReturnReservationIdWhenSeatIsReserved() throws Exception {
        when(reservationService.reserveSeat(EVENT_ID, SEAT_CODE)).thenReturn(RESERVATION_ID);
        String expectedBody = ContractJson.read("reserve-success.json");

        MockHttpServletResponse response = mockMvc.perform(post(RESERVE_PATH, EVENT_ID, SEAT_CODE.toLowerCase()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(reservationService).reserveSeat(EVENT_ID, SEAT_CODE);
    }

    @ParameterizedTest
    @EnumSource(ReservationError.class)
    void shouldReturnServerErrorWhenReservationIsRejected(ReservationError error) throws Exception {
        // characterizes current behavior, known defect: the generic advice answers before the reservation advice
        when(reservationService.reserveSeat(EVENT_ID, SEAT_CODE)).thenThrow(new ReservationException(error));
        String expectedBody = ContractJson.read("server-error.json");

        MockHttpServletResponse response = mockMvc.perform(post(RESERVE_PATH, EVENT_ID, SEAT_CODE))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), response.getStatus());
        ContractJson.assertMatchesIgnoringErrorId(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(reservationService).reserveSeat(EVENT_ID, SEAT_CODE);
    }

    @Test
    void shouldReturnServerErrorWhenEventIdIsNotNumeric() throws Exception {
        // characterizes current behavior, known defect: the generic advice answers before the reservation advice
        String expectedBody = ContractJson.read("server-error.json");

        MockHttpServletResponse response = mockMvc.perform(post(RESERVE_PATH, "abc", SEAT_CODE))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), response.getStatus());
        ContractJson.assertMatchesIgnoringErrorId(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verifyNoInteractions(reservationService);
    }
}
