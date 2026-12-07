package hu.otp.trace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.IOException;
import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;

class TraceIdRequestInterceptorTest {

    private final TraceIdRequestInterceptor interceptor = new TraceIdRequestInterceptor();

    private final MockClientHttpRequest request = new MockClientHttpRequest(HttpMethod.POST, URI.create("http://core/pay"));

    private final MockClientHttpResponse answer = new MockClientHttpResponse(new byte[0], HttpStatus.OK);

    private final ClientHttpRequestExecution execution = (req, body) -> answer;

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void shouldReplaceHeaderWithCurrentId() throws IOException {
        request.getHeaders().set(TraceIds.HEADER, "stale-id");
        MDC.put(TraceIds.MDC_KEY, "current-id");

        ClientHttpResponse response = interceptor.intercept(request, new byte[0], execution);

        assertSame(answer, response);
        assertEquals(List.of("current-id"), request.getHeaders().get(TraceIds.HEADER));
    }

    @Test
    void shouldSendNoHeaderWithoutCurrentId() throws IOException {
        ClientHttpResponse response = interceptor.intercept(request, new byte[0], execution);

        assertSame(answer, response);
        assertFalse(request.getHeaders().containsHeader(TraceIds.HEADER));
    }
}
