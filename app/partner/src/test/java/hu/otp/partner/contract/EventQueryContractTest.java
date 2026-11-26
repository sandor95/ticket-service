package hu.otp.partner.contract;

import static hu.otp.partner.knownobject.Events.BETON_HOFI_CONCERT;
import static hu.otp.partner.knownobject.Events._30Y_CONCERT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.util.List;

import hu.otp.partner.exception.NoEntityFoundException;
import hu.otp.partner.query.EventConverter;
import hu.otp.partner.query.EventQueryController;
import hu.otp.partner.query.EventQueryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = EventQueryController.class)
@Import(EventConverter.class)
class EventQueryContractTest {

    private static final Long UNKNOWN_EVENT_ID = 999L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private EventQueryService queryService;

    @Test
    void shouldReturnAllEventsWhenEventsExist() throws Exception {
        when(queryService.getAllEvents()).thenReturn(List.of(_30Y_CONCERT, BETON_HOFI_CONCERT));
        String expectedBody = ContractJson.read("get-events.json");

        MockHttpServletResponse response = mockMvc.perform(get("/getEvents")).andReturn().getResponse();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(queryService).getAllEvents();
    }

    @Test
    void shouldReturnEventDetailsWhenEventExists() throws Exception {
        when(queryService.getById(_30Y_CONCERT.getId())).thenReturn(_30Y_CONCERT);
        String expectedBody = ContractJson.read("get-event-details.json");

        MockHttpServletResponse response = mockMvc.perform(get("/getEvent/{id}", _30Y_CONCERT.getId()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(queryService).getById(_30Y_CONCERT.getId());
    }

    @Test
    void shouldReturnServerErrorWhenEventDoesNotExist() throws Exception {
        // characterizes current behavior, known defect: unknown event answers 500 instead of error code 90001
        when(queryService.getById(UNKNOWN_EVENT_ID)).thenThrow(new NoEntityFoundException("No event found"));
        String expectedBody = ContractJson.read("server-error.json");

        MockHttpServletResponse response = mockMvc.perform(get("/getEvent/{id}", UNKNOWN_EVENT_ID))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), response.getStatus());
        ContractJson.assertMatchesIgnoringErrorId(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(queryService).getById(UNKNOWN_EVENT_ID);
    }
}
