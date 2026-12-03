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
import hu.otp.partner.security.ApiKeyFilter;
import hu.otp.partner.security.PartnerProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = ReservationController.class)
@EnableConfigurationProperties(PartnerProperties.class)
@Import({ReservationValidator.class, ApiKeyFilter.class})
class ReservationContractTest {

    private static final String RESERVE_PATH = "/reserve/event/{eventId}/seat/{seatId}";

    private static final Long EVENT_ID = 1L;

    private static final String SEAT_CODE = "S2";

    private static final Long RESERVATION_ID = 42L;

    private static final String CALLER = ContractHeaders.CALLER;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ReservationService reservationService;

    @Test
    void shouldReturnReservationIdWhenSeatIsReserved() throws Exception {
        when(reservationService.reserveSeat(EVENT_ID, SEAT_CODE, CALLER)).thenReturn(RESERVATION_ID);
        String expectedBody = ContractJson.read("reserve-success.json");

        MockHttpServletResponse response = reserve(EVENT_ID, SEAT_CODE.toLowerCase());

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(reservationService).reserveSeat(EVENT_ID, SEAT_CODE, CALLER);
    }

    @ParameterizedTest
    @EnumSource(value = ReservationError.class, names = "SOLD_SEAT_NOT_CANCELLABLE", mode = EnumSource.Mode.EXCLUDE)
    void shouldReturnUnprocessableEntityWhenReservationIsRejected(ReservationError error) throws Exception {
        when(reservationService.reserveSeat(EVENT_ID, SEAT_CODE, CALLER)).thenThrow(new ReservationException(error));
        String expectedBody = ContractJson.read("reserve-rejected-" + error.errorCode + ".json");

        MockHttpServletResponse response = reserve(EVENT_ID, SEAT_CODE);

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(reservationService).reserveSeat(EVENT_ID, SEAT_CODE, CALLER);
    }

    @Test
    void shouldReturnUnprocessableEntityWhenEventIdIsNotNumeric() throws Exception {
        String expectedBody = ContractJson.read("reserve-rejected-90001.json");

        MockHttpServletResponse response = reserve("abc", SEAT_CODE);

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verifyNoInteractions(reservationService);
    }

    @Test
    void shouldReturnServerErrorWhenReservationFailsUnexpectedly() throws Exception {
        when(reservationService.reserveSeat(EVENT_ID, SEAT_CODE, CALLER)).thenThrow(new IllegalStateException("boom"));
        String expectedBody = ContractJson.read("server-error.json");

        MockHttpServletResponse response = reserve(EVENT_ID, SEAT_CODE);

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), response.getStatus());
        ContractJson.assertMatchesIgnoringErrorId(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
    }

    private MockHttpServletResponse reserve(Object eventId, String seatCode) throws Exception {
        return mockMvc.perform(post(RESERVE_PATH, eventId, seatCode).headers(ContractHeaders.valid()))
                      .andReturn().getResponse();
    }
}
