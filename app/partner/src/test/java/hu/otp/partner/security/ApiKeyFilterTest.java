package hu.otp.partner.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.Map;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ApiKeyFilterTest {

    private static final String NAME = "TICKET-API";

    private static final String KEY = "secret-key";

    private final ApiKeyFilter filter = new ApiKeyFilter(new PartnerProperties(Map.of(NAME, KEY)));

    private final MockHttpServletResponse response = new MockHttpServletResponse();

    private final MockFilterChain chain = new MockFilterChain();

    @Test
    void shouldPassTheRequestWhenNameAndKeyMatch() throws ServletException, IOException {
        MockHttpServletRequest request = request("/getEvents", NAME, KEY);

        filter.doFilter(request, response, chain);

        assertNotNull(chain.getRequest());
        assertEquals(200, response.getStatus());
    }

    @Test
    void shouldRejectWhenNameHeaderIsMissing() throws ServletException, IOException {
        filter.doFilter(request("/getEvents", null, KEY), response, chain);

        assertRejected();
    }

    @Test
    void shouldRejectWhenKeyHeaderIsMissing() throws ServletException, IOException {
        filter.doFilter(request("/getEvents", NAME, null), response, chain);

        assertRejected();
    }

    @Test
    void shouldRejectWhenNameIsUnknown() throws ServletException, IOException {
        filter.doFilter(request("/reserve/event/1/seat/S1", "OTHER-API", KEY), response, chain);

        assertRejected();
    }

    @Test
    void shouldRejectWhenKeyIsWrong() throws ServletException, IOException {
        filter.doFilter(request("/getEvent/1", NAME, "wrong-key"), response, chain);

        assertRejected();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/swagger-ui/index.html", "/swagger-ui.html", "/v3/api-docs", "/v3/api-docs/config", "/error"})
    void shouldPassOpenPathsWithoutCredentials(String path) throws ServletException, IOException {
        filter.doFilter(request(path, null, null), response, chain);

        assertNotNull(chain.getRequest());
        assertEquals(200, response.getStatus());
    }

    private void assertRejected() throws IOException {
        assertNull(chain.getRequest());
        assertEquals(401, response.getStatus());
        assertTrue(response.getContentType().startsWith("application/json"));
        assertEquals(ApiKeyFilter.UNAUTHORIZED_BODY, response.getContentAsString());
    }

    private static MockHttpServletRequest request(String path, String name, String key) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        if (name != null) {
            request.addHeader(ApiKeyFilter.NAME_HEADER, name);
        }
        if (key != null) {
            request.addHeader(ApiKeyFilter.KEY_HEADER, key);
        }
        return request;
    }
}
