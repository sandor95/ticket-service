package hu.otp.partner.contract;

import static hu.otp.partner.knownobject.Events.BETON_HOFI_CONCERT;
import static hu.otp.partner.knownobject.Events._30Y_CONCERT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

import hu.otp.partner.exception.NoEntityFoundException;
import hu.otp.partner.query.EventConverter;
import hu.otp.partner.query.EventMapperImpl;
import hu.otp.partner.query.EventQueryController;
import hu.otp.partner.query.EventQueryService;
import hu.otp.partner.security.ApiKeyFilter;
import hu.otp.partner.security.PartnerProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = EventQueryController.class)
@EnableConfigurationProperties(PartnerProperties.class)
@Import({EventConverter.class, EventMapperImpl.class, ApiKeyFilter.class})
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

        MockHttpServletResponse response = mockMvc.perform(get("/getEvents").headers(ContractHeaders.valid()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(queryService).getAllEvents();
    }

    @Test
    void shouldReturnEventDetailsWhenEventExists() throws Exception {
        when(queryService.getById(_30Y_CONCERT.getId())).thenReturn(_30Y_CONCERT);
        String expectedBody = ContractJson.read("get-event-details.json");

        MockHttpServletResponse response = mockMvc.perform(get("/getEvent/{id}", _30Y_CONCERT.getId())
                                                          .headers(ContractHeaders.valid()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        ContractJson.assertMatches(expectedBody, body);
        assertTrue(Pattern.compile("\"price\":4590[,}]").matcher(body).find(), body);
        assertFalse(body.contains("4590.0") || body.contains("E+"), body);
        verify(queryService).getById(_30Y_CONCERT.getId());
    }

    @Test
    void shouldReturnNotFoundWhenEventDoesNotExist() throws Exception {
        when(queryService.getById(UNKNOWN_EVENT_ID)).thenThrow(new NoEntityFoundException("No event found"));
        String expectedBody = ContractJson.read("get-event-not-found.json");

        MockHttpServletResponse response = mockMvc.perform(get("/getEvent/{id}", UNKNOWN_EVENT_ID)
                                                          .headers(ContractHeaders.valid()))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.NOT_FOUND.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(queryService).getById(UNKNOWN_EVENT_ID);
    }
}
