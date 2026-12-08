package hu.otp.ticket.service.ticket.api.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

import hu.otp.ticket.service.partner.client.model.EventDTO;
import hu.otp.ticket.service.partner.client.model.EventDataDTO;
import hu.otp.ticket.service.partner.client.model.EventDetailsDTO;
import hu.otp.ticket.service.partner.client.model.EventDetailsDataDTO;
import hu.otp.ticket.service.partner.client.model.SeatDTO;
import hu.otp.ticket.service.ticket.api.common.CommonService;
import hu.otp.ticket.service.ticket.api.exception.InvalidUserException;
import hu.otp.ticket.service.ticket.api.exception.PartnerRejectedException;
import hu.otp.ticket.service.ticket.api.exception.TicketApiExceptionHandler;
import hu.otp.ticket.service.ticket.api.partnerquery.EventConverter;
import hu.otp.ticket.service.ticket.api.partnerquery.EventQueryController;
import hu.otp.ticket.service.ticket.api.partnerquery.EventQueryService;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest
class PartnerEventContractTest {

    private static final String USER_TOKEN_HEADER = "x-user-token";

    private static final String CAPITALIZED_TOKEN_HEADER = "X-User-Token";

    private static final String USER_ID_PARAM = "userid";

    private static final Long USER_ID = 1000L;

    private static final String USER_TOKEN = "user-token-of-1000";

    private static final Long EVENT_ID = 1L;

    @SpringBootConfiguration
    @Import({EventQueryController.class, EventConverter.class, TicketApiExceptionHandler.class})
    static class SliceConfiguration {
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CommonService commonService;

    @MockitoBean
    private EventQueryService eventQueryService;

    @Test
    void shouldReturnEventListWhenUserIsValid() throws Exception {
        when(eventQueryService.getAllEventsFromPartner()).thenReturn(newYearsEveEvents());
        String expectedBody = ContractJson.read("get-all-events.json");

        MockHttpServletResponse response = mockMvc.perform(get("/partner/event/all")
                                                               .header(USER_TOKEN_HEADER, USER_TOKEN)
                                                               .param(USER_ID_PARAM, USER_ID.toString()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(commonService).validateToken(USER_ID, USER_TOKEN);
        verify(eventQueryService).getAllEventsFromPartner();
    }

    @Test
    void shouldReturnEventDetailsWhenUserIsValid() throws Exception {
        when(eventQueryService.getEvent(EVENT_ID)).thenReturn(newYearsEveDetails());
        String expectedBody = ContractJson.read("get-event-details.json");

        MockHttpServletResponse response = mockMvc.perform(get("/partner/event/{id}", EVENT_ID)
                                                               .header(USER_TOKEN_HEADER, USER_TOKEN)
                                                               .param(USER_ID_PARAM, USER_ID.toString()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        ContractJson.assertMatches(expectedBody, body);
        assertTrue(Pattern.compile("\"price\":1000[,}]").matcher(body).find(), body);
        assertFalse(body.contains("1000.0") || body.contains("E+"), body);
        verify(commonService).validateToken(USER_ID, USER_TOKEN);
        verify(eventQueryService).getEvent(EVENT_ID);
    }

    @Test
    void shouldReturnUnauthorizedWithInvalidTokenCodeWhenUserIsInvalid() throws Exception {
        doThrow(new InvalidUserException(ReservationError.TOKEN_INVALID))
                .when(commonService).validateToken(USER_ID, USER_TOKEN);
        String expectedBody = ContractJson.read("unauthorized-10051.json");

        MockHttpServletResponse response = mockMvc.perform(get("/partner/event/all")
                                                               .header(USER_TOKEN_HEADER, USER_TOKEN)
                                                               .param(USER_ID_PARAM, USER_ID.toString()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(commonService).validateToken(USER_ID, USER_TOKEN);
        verifyNoInteractions(eventQueryService);
    }

    @Test
    void shouldReturnUnauthorizedWithMissingTokenCodeWhenTokenIsMissing() throws Exception {
        doThrow(new InvalidUserException(ReservationError.TOKEN_MISSING))
                .when(commonService).validateToken(USER_ID, null);
        String expectedBody = ContractJson.read("unauthorized-10050.json");

        MockHttpServletResponse response = mockMvc.perform(get("/partner/event/{id}", EVENT_ID)
                                                               .param(USER_ID_PARAM, USER_ID.toString()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verifyNoInteractions(eventQueryService);
    }

    @Test
    void shouldReturnNotFoundWithEventErrorCodeWhenEventDoesNotExist() throws Exception {
        when(eventQueryService.getEvent(EVENT_ID)).thenThrow(new PartnerRejectedException(ReservationError.EVENT_NOT_EXISTS));
        String expectedBody = ContractJson.read("event-not-found.json");

        MockHttpServletResponse response = mockMvc.perform(get("/partner/event/{id}", EVENT_ID)
                                                               .header(USER_TOKEN_HEADER, USER_TOKEN)
                                                               .param(USER_ID_PARAM, USER_ID.toString()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.NOT_FOUND.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void shouldReturnServerErrorWhenPartnerRefusesTheApiKey() throws Exception {
        when(eventQueryService.getAllEventsFromPartner())
                .thenThrow(new PartnerRejectedException(ReservationError.PARTNER_UNAUTHORIZED));
        String expectedBody = ContractJson.read("partner-unauthorized.json");

        MockHttpServletResponse response = mockMvc.perform(get("/partner/event/all")
                                                               .header(USER_TOKEN_HEADER, USER_TOKEN)
                                                               .param(USER_ID_PARAM, USER_ID.toString()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void shouldReturnServiceUnavailableOnEventListWhenPartnerIsNotAvailable() throws Exception {
        when(eventQueryService.getAllEventsFromPartner())
                .thenThrow(new PartnerRejectedException(ReservationError.PARTNER_NOT_AVAILABLE));
        String expectedBody = ContractJson.read("partner-unavailable.json");

        MockHttpServletResponse response = mockMvc.perform(get("/partner/event/all")
                                                               .header(USER_TOKEN_HEADER, USER_TOKEN)
                                                               .param(USER_ID_PARAM, USER_ID.toString()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void shouldReturnServiceUnavailableOnEventDetailsWhenPartnerIsNotAvailable() throws Exception {
        when(eventQueryService.getEvent(EVENT_ID))
                .thenThrow(new PartnerRejectedException(ReservationError.PARTNER_NOT_AVAILABLE));
        String expectedBody = ContractJson.read("partner-unavailable.json");

        MockHttpServletResponse response = mockMvc.perform(get("/partner/event/{id}", EVENT_ID)
                                                               .header(USER_TOKEN_HEADER, USER_TOKEN)
                                                               .param(USER_ID_PARAM, USER_ID.toString()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/partner/event/all", "/partner/event/1"})
    void shouldTreatNonLowerCaseTokenHeaderAsMissing(String path) throws Exception {
        doThrow(new InvalidUserException(ReservationError.TOKEN_MISSING)).when(commonService).validateToken(USER_ID, null);

        MockHttpServletResponse response = mockMvc.perform(get(path)
                                                               .header(CAPITALIZED_TOKEN_HEADER, USER_TOKEN)
                                                               .param(USER_ID_PARAM, USER_ID.toString()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read("unauthorized-10050.json"),
                                   response.getContentAsString(StandardCharsets.UTF_8));
        verify(commonService).validateToken(USER_ID, null);
        verifyNoInteractions(eventQueryService);
    }

    @ParameterizedTest
    @CsvSource({"/partner/event/all, x-user-token", "/partner/event/all, X-User-Token",
                "/partner/event/1, x-user-token", "/partner/event/1, X-User-Token"})
    void shouldRejectRepeatedTokenHeaderAsInvalid(String path, String secondHeader) throws Exception {
        doThrow(new InvalidUserException(ReservationError.TOKEN_INVALID)).when(commonService).rejectRepeatedToken(USER_ID);

        MockHttpServletResponse response = mockMvc.perform(get(path)
                                                               .header(USER_TOKEN_HEADER, USER_TOKEN)
                                                               .header(secondHeader, USER_TOKEN)
                                                               .param(USER_ID_PARAM, USER_ID.toString()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read("unauthorized-10051.json"),
                                   response.getContentAsString(StandardCharsets.UTF_8));
        verify(commonService).rejectRepeatedToken(USER_ID);
        verifyNoMoreInteractions(commonService);
        verifyNoInteractions(eventQueryService);
    }

    private static EventDataDTO newYearsEveEvents() {
        EventDTO event = new EventDTO();
        event.setEventId(EVENT_ID);
        event.setTitle("Szilveszteri zártkörű rendezvény");
        event.setLocation("Greenwich");
        event.setStartTimeStamp(1577836800000L);
        event.setEndTimeStamp(1577844000000L);
        EventDataDTO events = new EventDataDTO();
        events.setData(List.of(event));
        events.setSuccess(true);
        return events;
    }

    private static EventDetailsDataDTO newYearsEveDetails() {
        EventDetailsDTO details = new EventDetailsDTO();
        details.setEventId(EVENT_ID);
        details.setSeats(List.of(seat("S1", true), seat("S2", false)));
        EventDetailsDataDTO detailsData = new EventDetailsDataDTO();
        detailsData.setData(details);
        detailsData.setSuccess(true);
        return detailsData;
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
