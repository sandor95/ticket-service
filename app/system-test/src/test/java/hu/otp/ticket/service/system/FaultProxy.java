package hu.otp.ticket.service.system;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.request;
import static com.github.tomakehurst.wiremock.client.WireMock.urlMatching;

import java.time.Duration;

import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.http.RequestMethod;
import com.github.tomakehurst.wiremock.matching.RequestPatternBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;

// NOTE: an HTTP proxy in front of one service that can delay the answer of one operation after the service processed
// it (answer lost) or stop the request before the service sees it (request lost)
final class FaultProxy extends GenericContainer<FaultProxy> {

    private static final int PORT = 8080;

    private WireMock admin;

    private ServiceContainer target;

    FaultProxy(String alias, Network network) {
        super("wiremock/wiremock:3.13.2");
        withNetwork(network);
        withNetworkAliases(alias);
        withExposedPorts(PORT);
        withCommand("--disable-banner", "--async-response-enabled=true");
        waitingFor(Wait.forHttp("/__admin/mappings").forPort(PORT));
    }

    void forwardTo(ServiceContainer service) {
        target = service;
        admin().resetMappings();
        admin().resetRequests();
        admin().register(any(anyUrl()).atPriority(10).willReturn(aResponse().proxiedFrom(service.internalUrl())));
    }

    ServiceContainer target() {
        return target;
    }

    void answerLate(String method, String urlRegex, Duration delay) {
        admin().register(request(method, urlMatching(urlRegex)).atPriority(1)
                                 .willReturn(aResponse().proxiedFrom(target.internalUrl()).withFixedDelay(millis(delay))));
    }

    void loseRequest(String method, String urlRegex) {
        admin().register(request(method, urlMatching(urlRegex)).atPriority(1)
                                 .willReturn(aResponse().withStatus(504).withFixedDelay(millis(Timing.LOST))));
    }

    int count(String method, String urlRegex) {
        return admin().find(new RequestPatternBuilder(RequestMethod.fromString(method), urlMatching(urlRegex))).size();
    }

    private WireMock admin() {
        if (admin == null) {
            admin = new WireMock(getHost(), getMappedPort(PORT));
        }
        return admin;
    }

    private static int millis(Duration duration) {
        return Math.toIntExact(duration.toMillis());
    }
}
