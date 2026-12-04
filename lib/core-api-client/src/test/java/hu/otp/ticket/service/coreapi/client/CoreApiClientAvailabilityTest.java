package hu.otp.ticket.service.coreapi.client;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.net.ServerSocket;
import java.time.Duration;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import hu.otp.ticket.service.core.api.client.model.PaymentRequestDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.ResourceAccessException;

class CoreApiClientAvailabilityTest {

    @RegisterExtension
    static WireMockExtension core = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void shouldThrowResourceAccessExceptionWhenCoreAnswersSlowerThanTheReadTimeout() {
        core.stubFor(post("/pay").willReturn(aResponse().withStatus(200).withFixedDelay(2000)));
        CoreApiClient client = client(core.baseUrl(), Duration.ofMillis(200));

        assertThrows(ResourceAccessException.class, () -> client.pay(new PaymentRequestDTO(), "token"));
    }

    @Test
    void shouldThrowResourceAccessExceptionWhenConnectionIsRefused() throws IOException {
        CoreApiClient client = client("http://localhost:" + unusedPort(), Duration.ofMillis(200));

        assertThrows(ResourceAccessException.class, () -> client.pay(new PaymentRequestDTO(), "token"));
    }

    private static int unusedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static CoreApiClient client(String baseUrl, Duration readTimeout) {
        CoreApiClientConfiguration configuration = new CoreApiClientConfiguration();
        return new CoreApiClient(configuration.coreApiConfigClient(baseUrl, Duration.ofSeconds(2), readTimeout));
    }
}
