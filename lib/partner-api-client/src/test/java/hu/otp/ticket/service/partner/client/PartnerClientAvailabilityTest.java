package hu.otp.ticket.service.partner.client;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.lang.reflect.Field;
import java.net.ServerSocket;
import java.time.Duration;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;

class PartnerClientAvailabilityTest {

    private static final String API_KEY = "test-partner-key";

    @RegisterExtension
    static WireMockExtension partner = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void shouldThrowResourceAccessExceptionWhenConnectionIsRefused() throws IOException {
        PartnerClient client = client("http://localhost:" + unusedPort(), Duration.ofSeconds(2), Duration.ofSeconds(2));

        assertThrows(ResourceAccessException.class, client::getEvents);
    }

    @Test
    void shouldThrowResourceAccessExceptionWhenPartnerAnswersSlowerThanTheReadTimeout() {
        partner.stubFor(get("/getEvents").willReturn(aResponse().withStatus(200).withFixedDelay(2000)));
        PartnerClient client = client(partner.baseUrl(), Duration.ofSeconds(2), Duration.ofMillis(200));

        assertThrows(ResourceAccessException.class, client::getEvents);
    }

    @Test
    void shouldApplyTheConfiguredTimeoutsToTheRequestFactory() throws ReflectiveOperationException {
        SimpleClientHttpRequestFactory factory =
                PartnerApiClientConfiguration.requestFactory(Duration.ofSeconds(10), Duration.ofSeconds(30));

        assertEquals(10_000, field(factory, "connectTimeout"));
        assertEquals(30_000, field(factory, "readTimeout"));
    }

    private static int unusedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static Object field(Object target, String name) throws ReflectiveOperationException {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static PartnerClient client(String baseUrl, Duration connectTimeout, Duration readTimeout) {
        ApiClient apiClient = new PartnerApiClientConfiguration()
                .partnerApiConfigClient(baseUrl, API_KEY, connectTimeout, readTimeout);
        return new PartnerClient(apiClient);
    }
}
