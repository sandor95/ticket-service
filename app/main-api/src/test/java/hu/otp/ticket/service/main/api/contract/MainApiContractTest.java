package hu.otp.ticket.service.main.api.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.regex.Pattern;

import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalType;
import hu.otp.ticket.service.main.api.common.TokenValidationService;
import hu.otp.ticket.service.main.api.controller.EventQueryController;
import hu.otp.ticket.service.main.api.controller.ReservationController;
import hu.otp.ticket.service.main.api.exception.MainApiExceptionHandler;
import hu.otp.ticket.service.main.api.exception.TokenValidationException;
import hu.otp.ticket.service.ticket.api.client.model.EventDTO;
import hu.otp.ticket.service.ticket.api.client.model.EventDetailsDTO;
import hu.otp.ticket.service.ticket.api.client.model.ReservationResponseDTO;
import hu.otp.ticket.service.ticket.api.client.model.SeatDTO;
import hu.otp.ticket.service.ticketapi.client.TicketApiClient;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

@WebMvcTest
class MainApiContractTest {

    private static final String USER_TOKEN_HEADER = "x-user-token";

    private static final String CAPITALIZED_TOKEN_HEADER = "X-User-Token";

    private static final Long USER_ID = 1000L;

    private static final String USER_TOKEN = "user-token-of-1000";

    private static final Long EVENT_ID = 1L;

    private static final String SEAT_CODE = "S2";

    private static final String CARD_ID = "C0001";

    private static final Integer EXPIRED_OR_INVALID_CODE = 10051;

    private static final Integer MISSING_CODE = 10050;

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
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        ContractJson.assertMatches(expectedBody, body);
        assertTrue(Pattern.compile("\"price\":1000[,}]").matcher(body).find(), body);
        assertFalse(body.contains("1000.0") || body.contains("E+"), body);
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
        reservation.setEndTime(OffsetDateTime.of(2026, 12, 31, 21, 0, 0, 0, ZoneOffset.UTC));
        reservation.setSuccess(true);
        when(ticketApiClient.reserveSeat(EVENT_ID, SEAT_CODE, USER_ID, CARD_ID, USER_TOKEN))
                .thenReturn(ResponseEntity.ok(reservation));
        String expectedBody = ContractJson.read("reservation-success.json");

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(tokenValidationService).validateToken(USER_ID, USER_TOKEN);
        verify(ticketApiClient).reserveSeat(EVENT_ID, SEAT_CODE, USER_ID, CARD_ID, USER_TOKEN);
    }

    @Test
    void shouldReturnUnauthorizedWithErrorCodeWhenTokenIsRejected() throws Exception {
        doThrow(new TokenValidationException(EXPIRED_OR_INVALID_CODE))
                .when(tokenValidationService).validateToken(USER_ID, USER_TOKEN);
        String expectedBody = ContractJson.read("token-rejected.json");

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(tokenValidationService).validateToken(USER_ID, USER_TOKEN);
        assertJournaledAs(JournalType.TOKEN_VALIDATION);
        verifyNoInteractions(ticketApiClient);
    }

    @Test
    void shouldReturnUnauthorizedWithMissingTokenCodeWhenTokenIsMissing() throws Exception {
        doThrow(new TokenValidationException(MISSING_CODE))
                .when(tokenValidationService).validateToken(USER_ID, USER_TOKEN);
        String expectedBody = ContractJson.read("token-missing.json");

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verifyNoInteractions(ticketApiClient);
    }

    @Test
    void shouldReturnInvalidTokenCodeWhenCoreAnswersWithoutErrorCode() throws Exception {
        doThrow(new TokenValidationException(null)).when(tokenValidationService).validateToken(USER_ID, USER_TOKEN);
        String expectedBody = ContractJson.read("token-rejected.json");

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void shouldPassTheStatusAndBodyThroughWhenTicketServiceRejects() throws Exception {
        String ticketApiBody = ContractJson.read("reservation-rejected.json");
        when(ticketApiClient.reserveSeat(EVENT_ID, SEAT_CODE, USER_ID, CARD_ID, USER_TOKEN))
                .thenThrow(downstreamError(HttpStatus.BAD_REQUEST, ticketApiBody));

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
        assertTrue(response.getContentType().startsWith(MediaType.APPLICATION_JSON_VALUE));
        ContractJson.assertMatches(ticketApiBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(tokenValidationService).validateToken(USER_ID, USER_TOKEN);
        verify(ticketApiClient).reserveSeat(EVENT_ID, SEAT_CODE, USER_ID, CARD_ID, USER_TOKEN);
        ArgumentCaptor<Journal> journal = ArgumentCaptor.forClass(Journal.class);
        verify(journalService).save(journal.capture());
        assertEquals(JournalType.ERROR, journal.getValue().getType());
        assertTrue(journal.getValue().getContent().contains("400 BAD_REQUEST"));
        assertTrue(journal.getValue().getContent().contains("\"errorCode\": 20010"));
        assertFalse(journal.getValue().getContent().contains(USER_TOKEN));
    }

    @Test
    void shouldPassTheStatusAndBodyThroughWhenTicketServiceRejectsTheToken() throws Exception {
        String ticketApiBody = ContractJson.read("token-rejected.json");
        when(ticketApiClient.getAllEvents(USER_ID, USER_TOKEN))
                .thenThrow(downstreamError(HttpStatus.UNAUTHORIZED, ticketApiBody));

        MockHttpServletResponse response = mockMvc.perform(get("/events/all")
                                                               .header(USER_TOKEN_HEADER, USER_TOKEN)
                                                               .param("userid", USER_ID.toString()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        ContractJson.assertMatches(ticketApiBody, response.getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void shouldPassThroughNotFoundWhenTicketServiceDoesNotKnowTheEvent() throws Exception {
        String ticketApiBody = ContractJson.read("event-not-found.json");
        when(ticketApiClient.getEventDetails(USER_ID, EVENT_ID, USER_TOKEN))
                .thenThrow(downstreamError(HttpStatus.NOT_FOUND, ticketApiBody));

        MockHttpServletResponse response = mockMvc.perform(get("/events/{id}/details", EVENT_ID)
                                                               .header(USER_TOKEN_HEADER, USER_TOKEN)
                                                               .param("userid", USER_ID.toString()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.NOT_FOUND.value(), response.getStatus());
        ContractJson.assertMatches(ticketApiBody, response.getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void shouldPassThroughServiceUnavailableWhenTicketServiceCannotReachThePartner() throws Exception {
        String ticketApiBody = ContractJson.read("partner-unavailable.json");
        when(ticketApiClient.getAllEvents(USER_ID, USER_TOKEN))
                .thenThrow(downstreamServerError(HttpStatus.SERVICE_UNAVAILABLE, ticketApiBody));

        MockHttpServletResponse response = mockMvc.perform(get("/events/all")
                                                               .header(USER_TOKEN_HEADER, USER_TOKEN)
                                                               .param("userid", USER_ID.toString()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE.value(), response.getStatus());
        assertTrue(response.getContentType().startsWith(MediaType.APPLICATION_JSON_VALUE));
        ContractJson.assertMatches(ticketApiBody, response.getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void shouldPassThroughServiceUnavailableWhenTheReservationCannotReachThePartner() throws Exception {
        String ticketApiBody = ContractJson.read("reservation-partner-unavailable.json");
        when(ticketApiClient.reserveSeat(EVENT_ID, SEAT_CODE, USER_ID, CARD_ID, USER_TOKEN))
                .thenThrow(downstreamServerError(HttpStatus.SERVICE_UNAVAILABLE, ticketApiBody));

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE.value(), response.getStatus());
        ContractJson.assertMatches(ticketApiBody, response.getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void shouldPassTheAcceptedStatusThroughWhenTheOutcomeIsPending() throws Exception {
        ReservationResponseDTO pending = new ReservationResponseDTO().transactionId("tx-0001").success(false).errorCode(20999);
        when(ticketApiClient.reserveSeat(EVENT_ID, SEAT_CODE, USER_ID, CARD_ID, USER_TOKEN))
                .thenReturn(ResponseEntity.status(HttpStatus.ACCEPTED).body(pending));

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.ACCEPTED.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read("reservation-pending.json"),
                                   response.getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void shouldAnswerPendingWhenTicketServiceGivesNoAnswer() throws Exception {
        assertNoAnswerIsPending(new ResourceAccessException("Read timed out"));
    }

    @Test
    void shouldAnswerPendingWhenTicketServiceFailsWithoutBody() throws Exception {
        assertNoAnswerIsPending(downstreamServerError(HttpStatus.BAD_GATEWAY, ""));
    }

    @Test
    void shouldAnswerPendingWhenTicketServiceFailsWithUnparsableBody() throws Exception {
        assertNoAnswerIsPending(downstreamServerError(HttpStatus.INTERNAL_SERVER_ERROR, "<html>crash</html>"));
    }

    private void assertNoAnswerIsPending(RuntimeException failure) throws Exception {
        when(ticketApiClient.reserveSeat(EVENT_ID, SEAT_CODE, USER_ID, CARD_ID, USER_TOKEN)).thenThrow(failure);

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.ACCEPTED.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read("reservation-no-answer.json"),
                                   response.getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void shouldReturnServerErrorWhenAnUnexpectedErrorOccurs() throws Exception {
        when(ticketApiClient.reserveSeat(EVENT_ID, SEAT_CODE, USER_ID, CARD_ID, USER_TOKEN))
                .thenThrow(new IllegalStateException("unexpected"));
        String expectedBody = ContractJson.read("unexpected-error.json");

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), response.getStatus());
        ContractJson.assertMatchesIgnoringErrorId(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        assertJournaledAs(JournalType.ERROR);
    }

    private void assertJournaledAs(JournalType expectedType) {
        ArgumentCaptor<Journal> journal = ArgumentCaptor.forClass(Journal.class);
        verify(journalService).save(journal.capture());
        assertEquals(expectedType, journal.getValue().getType());
    }

    private static HttpClientErrorException downstreamError(HttpStatus status, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return HttpClientErrorException.create(status, status.getReasonPhrase(), headers,
                                               body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }

    private static HttpServerErrorException downstreamServerError(HttpStatus status, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return HttpServerErrorException.create(status, status.getReasonPhrase(), headers,
                                               body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }

    @Test
    void shouldAcceptTokenHeaderWhateverItsCaseWhenListingEvents() throws Exception {
        when(ticketApiClient.getAllEvents(USER_ID, USER_TOKEN)).thenReturn(List.of(newYearsEve()));

        MockHttpServletResponse response = mockMvc.perform(get("/events/all")
                                                               .header(CAPITALIZED_TOKEN_HEADER, USER_TOKEN)
                                                               .param("userid", USER_ID.toString()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read("get-all-events.json"),
                                   response.getContentAsString(StandardCharsets.UTF_8));
        verify(tokenValidationService).validateToken(USER_ID, USER_TOKEN);
    }

    @Test
    void shouldAcceptTokenHeaderWhateverItsCaseWhenQueryingEventDetails() throws Exception {
        EventDetailsDTO details = new EventDetailsDTO();
        details.setEventId(EVENT_ID);
        details.setSeats(List.of(seat("S1", true), seat("S2", false)));
        when(ticketApiClient.getEventDetails(USER_ID, EVENT_ID, USER_TOKEN)).thenReturn(details);

        MockHttpServletResponse response = mockMvc.perform(get("/events/{id}/details", EVENT_ID)
                                                               .header(CAPITALIZED_TOKEN_HEADER, USER_TOKEN)
                                                               .param("userid", USER_ID.toString()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read("get-event-details.json"),
                                   response.getContentAsString(StandardCharsets.UTF_8));
        verify(tokenValidationService).validateToken(USER_ID, USER_TOKEN);
    }

    @Test
    void shouldAcceptTokenHeaderWhateverItsCaseWhenReserving() throws Exception {
        ReservationResponseDTO reservation = new ReservationResponseDTO();
        reservation.setTransactionId("tx-0001");
        reservation.setSuccess(true);
        when(ticketApiClient.reserveSeat(EVENT_ID, SEAT_CODE, USER_ID, CARD_ID, USER_TOKEN))
                .thenReturn(ResponseEntity.ok(reservation));

        MockHttpServletResponse response = performReservation(CAPITALIZED_TOKEN_HEADER);

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        verify(tokenValidationService).validateToken(USER_ID, USER_TOKEN);
        verify(ticketApiClient).reserveSeat(EVENT_ID, SEAT_CODE, USER_ID, CARD_ID, USER_TOKEN);
    }

    private MockHttpServletResponse performReservation() throws Exception {
        return performReservation(USER_TOKEN_HEADER);
    }

    private MockHttpServletResponse performReservation(String tokenHeader) throws Exception {
        return mockMvc.perform(post("/reservation")
                                   .header(tokenHeader, USER_TOKEN)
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
        seat.setPrice(new BigDecimal("1000"));
        seat.setCurrency("HUF");
        seat.setReserved(reserved);
        return seat;
    }
}
