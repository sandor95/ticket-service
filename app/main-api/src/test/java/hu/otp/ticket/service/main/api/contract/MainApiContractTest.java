package hu.otp.ticket.service.main.api.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.main.api.common.TokenValidationService;
import hu.otp.ticket.service.main.api.controller.EventQueryController;
import hu.otp.ticket.service.main.api.controller.ReservationController;
import hu.otp.ticket.service.main.api.exception.MainApiExceptionHandler;
import hu.otp.ticket.service.main.api.exception.TokenValidationException;
import hu.otp.ticket.service.ticketapi.client.TicketApiClient;
import hu.otp.ticket.service.ticket.api.client.model.EventDTO;
import hu.otp.ticket.service.ticket.api.client.model.EventDetailsDTO;
import hu.otp.ticket.service.ticket.api.client.model.ReservationResponseDTO;
import hu.otp.ticket.service.ticket.api.client.model.SeatDTO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.HttpClientErrorException;

@WebMvcTest
class MainApiContractTest {

    private static final String USER_TOKEN_HEADER = "x-user-token";

    private static final Long USER_ID = 1000L;

    private static final String USER_TOKEN = "user-token-of-1000";

    private static final Long EVENT_ID = 1L;

    private static final String SEAT_CODE = "S2";

    private static final String CARD_ID = "C0001";

    private static final Integer EXPIRED_OR_INVALID_CODE = 10051;

    @SpringBootConfiguration
    @Import({EventQueryController.class, ReservationController.class, MainApiExceptionHandler.class})
    static class SliceConfiguration {
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TokenValidationService tokenValidationService;

    @MockitoBean
    private TicketApiClient ticketApiClient;

    @MockitoBean
    private JournalService journalService;

    @Test
    void shouldReturnEventListWhenTokenIsValid() throws Exception {
        when(ticketApiClient.getAllEvents(USER_ID, USER_TOKEN)).thenReturn(List.of(newYearsEve()));
        String expectedBody = ContractJson.read("get-all-events.json");

        MockHttpServletResponse response = mockMvc.perform(get("/events/all")
                                                               .header(USER_TOKEN_HEADER, USER_TOKEN)
                                                               .param("userid", USER_ID.toString()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(tokenValidationService).validateToken(USER_ID, USER_TOKEN);
        verify(ticketApiClient).getAllEvents(USER_ID, USER_TOKEN);
    }

    @Test
    void shouldReturnEventDetailsWhenTokenIsValid() throws Exception {
        EventDetailsDTO details = new EventDetailsDTO();
        details.setEventId(EVENT_ID);
        details.setSeats(List.of(seat("S1", true), seat("S2", false)));
        when(ticketApiClient.getEventDetails(USER_ID, EVENT_ID, USER_TOKEN)).thenReturn(details);
        String expectedBody = ContractJson.read("get-event-details.json");

        MockHttpServletResponse response = mockMvc.perform(get("/events/{id}/details", EVENT_ID)
                                                               .header(USER_TOKEN_HEADER, USER_TOKEN)
                                                               .param("userid", USER_ID.toString()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(tokenValidationService).validateToken(USER_ID, USER_TOKEN);
        verify(ticketApiClient).getEventDetails(USER_ID, EVENT_ID, USER_TOKEN);
    }

    @Test
    void shouldReturnReservationDetailsWhenSeatIsReserved() throws Exception {
        ReservationResponseDTO reservation = new ReservationResponseDTO();
        reservation.setTransactionId("tx-0001");
        reservation.setEventName("Szilveszteri zártkörű rendezvény");
        reservation.setSeatCode(SEAT_CODE);
        reservation.setStartTime(OffsetDateTime.of(2026, 12, 31, 19, 0, 0, 0, ZoneOffset.UTC));
        reservation.setSuccess(true);
        when(ticketApiClient.reserveSeat(EVENT_ID, SEAT_CODE, USER_ID, CARD_ID, USER_TOKEN)).thenReturn(reservation);
        String expectedBody = ContractJson.read("reservation-success.json");

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(tokenValidationService).validateToken(USER_ID, USER_TOKEN);
        verify(ticketApiClient).reserveSeat(EVENT_ID, SEAT_CODE, USER_ID, CARD_ID, USER_TOKEN);
    }

    @Test
    void shouldReturnBadRequestWithCredentialErrorWhenTokenIsRejected() throws Exception {
        doThrow(new TokenValidationException(EXPIRED_OR_INVALID_CODE))
                .when(tokenValidationService).validateToken(USER_ID, USER_TOKEN);
        String expectedBody = ContractJson.read("token-rejected.json");

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
        ContractJson.assertMatchesIgnoringErrorId(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(tokenValidationService).validateToken(USER_ID, USER_TOKEN);
        verify(journalService).save(any(Journal.class));
        verifyNoInteractions(ticketApiClient);
    }

    @Test
    void shouldReturnBadRequestWithoutErrorCodeWhenTicketServiceRejects() throws Exception {
        // characterizes current behavior, known defect: the error code of the ticket service is lost
        when(ticketApiClient.reserveSeat(EVENT_ID, SEAT_CODE, USER_ID, CARD_ID, USER_TOKEN))
                .thenThrow(new HttpClientErrorException(HttpStatus.BAD_REQUEST));
        String expectedBody = ContractJson.read("unexpected-error.json");

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
        ContractJson.assertMatchesIgnoringErrorId(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(tokenValidationService).validateToken(USER_ID, USER_TOKEN);
        verify(ticketApiClient).reserveSeat(EVENT_ID, SEAT_CODE, USER_ID, CARD_ID, USER_TOKEN);
        verify(journalService).save(any(Journal.class));
    }

    private MockHttpServletResponse performReservation() throws Exception {
        return mockMvc.perform(post("/reservation")
                                   .header(USER_TOKEN_HEADER, USER_TOKEN)
                                   .param("eventid", EVENT_ID.toString())
                                   .param("seatcode", SEAT_CODE)
                                   .param("userid", USER_ID.toString())
                                   .param("cardid", CARD_ID))
                      .andReturn().getResponse();
    }

    private static EventDTO newYearsEve() {
        EventDTO event = new EventDTO();
        event.setEventId(EVENT_ID);
        event.setTitle("Szilveszteri zártkörű rendezvény");
        event.setLocation("Greenwich");
        event.setStartTimeStamp(1577836800000L);
        event.setEndTimeStamp(1577844000000L);
        return event;
    }

    private static SeatDTO seat(String seatCode, boolean reserved) {
        SeatDTO seat = new SeatDTO();
        seat.setId(seatCode);
        seat.setPrice(1000);
        seat.setCurrency("HUF");
        seat.setReserved(reserved);
        return seat;
    }
}
