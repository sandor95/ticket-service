package hu.otp.trace;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// NOTE: proves on a real Tomcat that the /error dispatch runs with the id of the original request (brief D28-7)
@SpringBootTest(classes = TraceIdFilterErrorDispatchTest.TestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TraceIdFilterErrorDispatchTest {

    static final List<String> ERROR_DISPATCH_IDS = new CopyOnWriteArrayList<>();

    @LocalServerPort
    private int port;

    @Test
    void shouldRunErrorDispatchWithIdOfOriginalRequest() throws IOException, InterruptedException {
        ERROR_DISPATCH_IDS.clear();
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/probe/fail"))
                                         .header(TraceIds.HEADER, "error-dispatch-id")
                                         .build();

        HttpResponse<String> answer;
        try (LogCapture capture = new LogCapture(TraceIdFilter.class);
             HttpClient client = HttpClient.newHttpClient()) {
            answer = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertEquals(1, capture.events().size());
        }

        assertEquals(500, answer.statusCode());
        assertEquals("error-dispatch-id", answer.headers().firstValue(TraceIds.HEADER).orElseThrow());
        assertEquals(List.of("error-dispatch-id"), ERROR_DISPATCH_IDS);
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import({TraceWebConfiguration.class, ProbeController.class})
    static class TestApplication {

        @Bean
        FilterRegistrationBean<Filter> errorDispatchProbe() {
            FilterRegistrationBean<Filter> registration = new FilterRegistrationBean<>((request, response, chain) -> {
                ERROR_DISPATCH_IDS.add(TraceIds.current());
                chain.doFilter(request, response);
            });
            registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
            registration.setDispatcherTypes(DispatcherType.ERROR);
            return registration;
        }
    }

    @RestController
    static class ProbeController {

        @GetMapping("/probe/fail")
        void fail(HttpServletResponse response) throws IOException {
            response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
    }
}
