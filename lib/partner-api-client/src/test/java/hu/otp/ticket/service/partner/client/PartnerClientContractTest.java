package hu.otp.ticket.service.partner.client;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import hu.otp.ticket.service.partner.client.model.EventDTO;
import hu.otp.ticket.service.partner.client.model.EventDataDTO;
import hu.otp.ticket.service.partner.client.model.EventDetailsDataDTO;
import hu.otp.ticket.service.partner.client.model.SeatDTO;
import hu.otp.ticket.service.partner.client.model.TicketStatusDTO;
import hu.otp.trace.TraceIds;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;

class PartnerClientContractTest {

    private static final Path PROVIDER_CONTRACTS = Path.of("../../app/partner/src/test/resources/contract/partner");

    private static final String API_KEY = "test-partner-key";

    @RegisterExtension
    static WireMockExtension partner = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private PartnerClient client;

    @BeforeEach
    void setUp() {
        ApiClient apiClient = new PartnerApiClientConfiguration().partnerApiConfigClient(partner.baseUrl(), API_KEY,
                Duration.ofSeconds(10), Duration.ofSeconds(30));
        client = new PartnerClient(apiClient);
    }

    @Test
    void shouldMapEventListWhenPartnerAnswersWithEvents() throws IOException {
        partner.stubFor(get("/getEvents").willReturn(json(200, "get-events.json")));

        EventDataDTO events = client.getEvents();

        assertTrue(events.getSuccess());
        assertEquals(2, events.getData().size());
        EventDTO firstEvent = events.getData().get(0);
        assertEquals(123L, firstEvent.getEventId());
        assertEquals("30Y - gigahétvége", firstEvent.getTitle());
        assertEquals("Eger", firstEvent.getLocation());
        assertEquals(1716660000000L, firstEvent.getStartTimeStamp());
        assertEquals(1716760799000L, firstEvent.getEndTimeStamp());
        partner.verify(getRequestedFor(urlPathEqualTo("/getEvents")));
    }

    @Test
    void shouldSendApiNameAndKeyOnEveryCall() throws IOException {
        partner.stubFor(get("/getEvents").willReturn(json(200, "get-events.json")));
        partner.stubFor(get("/getEvent/123").willReturn(json(200, "get-event-details.json")));
        partner.stubFor(post("/hold/event/1/seat/S2").willReturn(json(200, "hold-held.json")));

        client.getEvents();
        client.getEvent(123L);
        client.holdSeat("1", "S2", "tx-1");

        partner.verify(getRequestedFor(urlPathEqualTo("/getEvents")).withHeader("x-api-name", equalTo("TICKET-API"))
                                                                    .withHeader("x-api-key", equalTo(API_KEY)));
        partner.verify(getRequestedFor(urlPathEqualTo("/getEvent/123")).withHeader("x-api-name", equalTo("TICKET-API"))
                                                                       .withHeader("x-api-key", equalTo(API_KEY)));
        partner.verify(postRequestedFor(urlPathEqualTo("/hold/event/1/seat/S2"))
                               .withHeader("x-api-name", equalTo("TICKET-API"))
                               .withHeader("x-api-key", equalTo(API_KEY)));
    }

    @Test
    void shouldMapSeatsWhenPartnerAnswersWithEventDetails() throws IOException {
        partner.stubFor(get("/getEvent/123").willReturn(json(200, "get-event-details.json")));

        EventDetailsDataDTO details = client.getEvent(123L);

        assertTrue(details.getSuccess());
        assertEquals(123L, details.getData().getEventId());
        assertEquals(4, details.getData().getSeats().size());
        SeatDTO reservedSeat = details.getData().getSeats().stream()
                                      .filter(seat -> "S3".equals(seat.getId()))
                                      .findFirst()
                                      .orElseThrow();
        assertEquals(new BigDecimal("4590"), reservedSeat.getPrice());
        assertEquals("HUF", reservedSeat.getCurrency());
        assertTrue(reservedSeat.getReserved());
        partner.verify(getRequestedFor(urlPathEqualTo("/getEvent/123")));
    }

    @Test
    void shouldThrowServerErrorWhenPartnerAnswersWithServerError() throws IOException {
        partner.stubFor(post("/hold/event/1/seat/S2").willReturn(json(500, "server-error.json")));

        HttpServerErrorException exception = assertThrows(HttpServerErrorException.class,
                                                          () -> client.holdSeat("1", "S2", "tx-1"));

        assertEquals(500, exception.getStatusCode().value());
    }

    @Test
    void shouldSendTransactionIdAndMapHoldExpiryWhenSeatIsHeld() throws IOException {
        partner.stubFor(post("/hold/event/2/seat/S1").willReturn(json(200, "hold-held.json")));

        TicketStatusDTO held = client.holdSeat("2", "S1", "tx-1");

        assertEquals(TicketStatusDTO.StatusEnum.HELD, held.getStatus());
        assertEquals(1796293800000L, held.getHoldExpiresAt());
        assertNull(held.getReservationId());
        partner.verify(postRequestedFor(urlPathEqualTo("/hold/event/2/seat/S1")).withHeader("x-transaction-id", equalTo("tx-1"))
                                                                                .withHeader("x-api-name", equalTo("TICKET-API")));
    }

    @Test
    void shouldMapReservationIdWhenSeatIsConfirmed() throws IOException {
        partner.stubFor(post("/confirm/event/2/seat/S1").willReturn(json(200, "confirm-sold.json")));

        TicketStatusDTO sold = client.confirmSeat("2", "S1", "tx-1");

        assertEquals(TicketStatusDTO.StatusEnum.SOLD, sold.getStatus());
        assertEquals(4242L, sold.getReservationId());
        partner.verify(postRequestedFor(urlPathEqualTo("/confirm/event/2/seat/S1"))
                               .withHeader("x-transaction-id", equalTo("tx-1")));
    }

    @Test
    void shouldSendTheReasonWhenCancelling() throws IOException {
        partner.stubFor(post("/cancel/event/2/seat/S1").willReturn(json(200, "cancel-free.json")));

        TicketStatusDTO free = client.cancelSeat("2", "S1", "tx-1", "payment rejected 10101");

        assertEquals(TicketStatusDTO.StatusEnum.FREE, free.getStatus());
        partner.verify(postRequestedFor(urlPathEqualTo("/cancel/event/2/seat/S1"))
                               .withHeader("x-transaction-id", equalTo("tx-1"))
                               .withRequestBody(equalToJson("{\"reason\":\"payment rejected 10101\"}")));
    }

    @Test
    void shouldThrowClientErrorWithTheBodyWhenSeatOperationIsRejected() throws IOException {
        partner.stubFor(post("/hold/event/2/seat/S1").willReturn(json(422, "seat-rejected-90010.json")));
        partner.stubFor(post("/cancel/event/2/seat/S1").willReturn(json(409, "cancel-rejected-90011.json")));

        HttpClientErrorException hold = assertThrows(HttpClientErrorException.class, () -> client.holdSeat("2", "S1", "tx-1"));
        HttpClientErrorException cancel = assertThrows(HttpClientErrorException.class,
                                                       () -> client.cancelSeat("2", "S1", "tx-1", "reason"));

        assertEquals(422, hold.getStatusCode().value());
        assertTrue(hold.getResponseBodyAsString().contains("90010"));
        assertEquals(409, cancel.getStatusCode().value());
        assertTrue(cancel.getResponseBodyAsString().contains("90011"));
    }

    @Test
    void shouldReadFractionalSeatPriceExactly() throws IOException {
        String body = Files.readString(PROVIDER_CONTRACTS.resolve("get-event-details.json"), StandardCharsets.UTF_8)
                           .replace("{ \"id\": \"S3\", \"price\": 4590,", "{ \"id\": \"S3\", \"price\": 1999.5,");
        partner.stubFor(get("/getEvent/123").willReturn(aResponse().withStatus(200)
                                                                   .withHeader("Content-Type", "application/json")
                                                                   .withBody(body)));

        EventDetailsDataDTO details = client.getEvent(123L);

        assertEquals(new BigDecimal("1999.5"), details.getData().getSeats().stream()
                                                      .filter(seat -> "S3".equals(seat.getId()))
                                                      .findFirst().orElseThrow().getPrice());
    }

    @Test
    void shouldSendCurrentTraceIdOnce() throws IOException {
        partner.stubFor(get("/getEvents").willReturn(json(200, "get-events.json")));
        try (TraceIds.Scope scope = TraceIds.open("client-trace-id")) {
            client.getEvents();
        }

        LoggedRequest sent = partner.findAll(getRequestedFor(urlPathEqualTo("/getEvents"))).getFirst();
        assertEquals(List.of("client-trace-id"), sent.header(TraceIds.HEADER).values());
    }

    @Test
    void shouldSendNoTraceIdWithoutCurrentId() throws IOException {
        partner.stubFor(get("/getEvents").willReturn(json(200, "get-events.json")));

        client.getEvents();

        partner.verify(getRequestedFor(urlPathEqualTo("/getEvents")).withoutHeader(TraceIds.HEADER));
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder json(int status, String contractFile)
            throws IOException {
        String body = Files.readString(PROVIDER_CONTRACTS.resolve(contractFile), StandardCharsets.UTF_8);
        return aResponse().withStatus(status)
                          .withHeader("Content-Type", "application/json")
                          .withBody(body);
    }
}
