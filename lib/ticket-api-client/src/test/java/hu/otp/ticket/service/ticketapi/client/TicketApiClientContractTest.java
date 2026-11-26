package hu.otp.ticket.service.ticketapi.client;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import hu.otp.ticket.service.ticket.api.client.ApiClient;
import hu.otp.ticket.service.ticket.api.client.model.EventDTO;
import hu.otp.ticket.service.ticket.api.client.model.EventDetailsDTO;
import hu.otp.ticket.service.ticket.api.client.model.ReservationResponseDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class TicketApiClientContractTest {

    private static final Path PROVIDER_CONTRACTS = Path.of("../../app/ticket-api/src/test/resources/contract/ticket");

    private static final Long TIMEOUT_MILLIS = 5000L;

    private static final String USER_TOKEN_HEADER = "x-user-token";

    private static final String USER_TOKEN = "user-token-of-1000";

    private static final Long USER_ID = 1000L;

    private static final Long EVENT_ID = 1L;

    @RegisterExtension
    static WireMockExtension ticket = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private TicketApiClient client;

    @BeforeEach
    void setUp() {
        ApiClient apiClient = new TicketApiClientConfiguration().ticketApiConfigClient(ticket.baseUrl(), TIMEOUT_MILLIS);
        client = new TicketApiClient(apiClient);
    }

    @Test
    void shouldMapEventListWhenTicketServiceAnswersWithEvents() throws IOException {
        ticket.stubFor(get(urlPathEqualTo("/partner/event/all")).willReturn(json("get-all-events.json")));

        List<EventDTO> events = client.getAllEvents(USER_ID, USER_TOKEN);

        assertEquals(1, events.size());
        EventDTO event = events.get(0);
        assertEquals(EVENT_ID, event.getEventId());
        assertEquals("Szilveszteri zártkörű rendezvény", event.getTitle());
        assertEquals(1577836800000L, event.getStartTimeStamp());
        ticket.verify(getRequestedFor(urlPathEqualTo("/partner/event/all"))
                          .withQueryParam("userid", equalTo(USER_ID.toString()))
                          .withHeader(USER_TOKEN_HEADER, equalTo(USER_TOKEN)));
    }

    @Test
    void shouldMapSeatsWhenTicketServiceAnswersWithEventDetails() throws IOException {
        ticket.stubFor(get(urlPathEqualTo("/partner/event/1")).willReturn(json("get-event-details.json")));

        EventDetailsDTO details = client.getEventDetails(USER_ID, EVENT_ID, USER_TOKEN);

        assertEquals(EVENT_ID, details.getEventId());
        assertEquals(2, details.getSeats().size());
        assertTrue(details.getSeats().get(0).getReserved());
    }

    @Test
    void shouldMapReservationWhenTicketServiceReservesTheSeat() throws IOException {
        ticket.stubFor(post(urlPathMatching("/reserve/event/.*")).willReturn(json("reserve-success.json")));
        OffsetDateTime expectedStart = OffsetDateTime.of(2026, 12, 31, 20, 0, 0, 0, ZoneOffset.ofHours(1));

        ReservationResponseDTO reservation = client.reserveSeat(EVENT_ID, "S2", USER_ID, "C0001", USER_TOKEN);

        assertTrue(reservation.getSuccess());
        assertEquals("tx-0001", reservation.getTransactionId());
        assertEquals("S2", reservation.getSeatCode());
        assertEquals(expectedStart.toInstant(), reservation.getStartTime().toInstant());
        assertNull(reservation.getEndTime());
        ticket.verify(postRequestedFor(urlPathMatching("/reserve/event/(@|%40)1/seat/(@|%40)S2"))
                          .withQueryParam("userid", equalTo(USER_ID.toString()))
                          .withQueryParam("cardid", equalTo("C0001")));
    }

    private static ResponseDefinitionBuilder json(String contractFile) throws IOException {
        String body = Files.readString(PROVIDER_CONTRACTS.resolve(contractFile), StandardCharsets.UTF_8);
        return aResponse().withStatus(200)
                          .withHeader("Content-Type", "application/json")
                          .withBody(body);
    }
}
