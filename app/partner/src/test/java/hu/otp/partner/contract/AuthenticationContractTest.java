package hu.otp.partner.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;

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
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = EventQueryController.class)
@EnableConfigurationProperties(PartnerProperties.class)
@Import({EventConverter.class, EventMapperImpl.class, ApiKeyFilter.class})
class AuthenticationContractTest {

    private static final String EVENTS_PATH = "/getEvents";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private EventQueryService queryService;

    @Test
    void shouldReturnUnauthorizedWhenHeadersAreMissing() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get(EVENTS_PATH)).andReturn().getResponse();

        assertUnauthorized(response);
    }

    @Test
    void shouldReturnUnauthorizedWhenCallerIsUnknown() throws Exception {
        HttpHeaders headers = ContractHeaders.with("OTHER-API", ContractHeaders.KEY);

        MockHttpServletResponse response = mockMvc.perform(get(EVENTS_PATH).headers(headers)).andReturn().getResponse();

        assertUnauthorized(response);
    }

    @Test
    void shouldReturnUnauthorizedWhenKeyIsWrong() throws Exception {
        HttpHeaders headers = ContractHeaders.with(ContractHeaders.CALLER, "wrong-key");

        MockHttpServletResponse response = mockMvc.perform(get(EVENTS_PATH).headers(headers)).andReturn().getResponse();

        assertUnauthorized(response);
    }

    private void assertUnauthorized(MockHttpServletResponse response) throws Exception {
        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        assertTrue(response.getContentType().startsWith(MediaType.APPLICATION_JSON_VALUE));
        ContractJson.assertMatches(ContractJson.read("unauthorized.json"), response.getContentAsString(StandardCharsets.UTF_8));
        verifyNoInteractions(queryService);
    }
}
