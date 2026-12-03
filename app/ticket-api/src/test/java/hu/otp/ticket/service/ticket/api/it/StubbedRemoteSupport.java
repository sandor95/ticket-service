package hu.otp.ticket.service.ticket.api.it;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.MappingBuilder;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

// NOTE: core-api and partner are WireMock stubs; durations are scaled down (phases.md section 2)
@AutoConfigureMockMvc
abstract class StubbedRemoteSupport extends IntegrationTestSupport {

    static final String SEAT = "S1";

    private static final String RESERVE_PATH = "/reserve/event/@{eventId}/seat/@{seatCode}";

    static final Duration PARTNER_READ_TIMEOUT = Duration.ofMillis(1000);

    static final Duration CORE_READ_TIMEOUT = Duration.ofMillis(2500);

    static final WireMockServer REMOTE = new WireMockServer(wireMockConfig().dynamicPort());

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    static {
        REMOTE.start();
    }

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    record Answer(int status, JsonNode body) {

        String transactionId() {
            return body.path("transactionId").isString() ? body.path("transactionId").asString() : null;
        }

        Integer errorCode() {
            return body.path("errorCode").isInt() ? body.path("errorCode").intValue() : null;
        }
    }

    @DynamicPropertySource
    static void remoteServices(DynamicPropertyRegistry registry) {
        registry.add("core-api.url", () -> REMOTE.baseUrl() + "/");
        registry.add("partner-api.url", () -> REMOTE.baseUrl() + "/");
        registry.add("partner-api.read-timeout", PARTNER_READ_TIMEOUT::toString);
        registry.add("core-api.read-timeout", CORE_READ_TIMEOUT::toString);
    }

    @BeforeEach
    void resetStubs() {
        REMOTE.resetAll();
        REMOTE.stubFor(post(urlPathMatching("/token/validate/.*")).willReturn(okJson("{\"result\":\"SUCCESS\"}")));
    }

    void stubEvent(long eventId, Instant start) {
        String event = "{\"eventId\":" + eventId + ",\"title\":\"Event " + eventId + "\",\"location\":\"Budapest\","
                       + "\"startTimeStamp\":" + start.toEpochMilli() + ",\"endTimeStamp\":"
                       + start.plus(Duration.ofHours(2)).toEpochMilli() + "}";
        REMOTE.stubFor(get(urlEqualTo("/getEvents")).willReturn(okJson("{\"success\":true,\"data\":[" + event + "]}")));
        REMOTE.stubFor(get(urlEqualTo("/getEvent/" + eventId)).willReturn(okJson(
                "{\"success\":true,\"data\":{\"eventId\":" + eventId + ",\"seats\":[{\"id\":\"" + SEAT
                + "\",\"price\":2000,\"currency\":\"HUF\",\"reserved\":false}]}}")));
    }

    void stubPurchase(long eventId) {
        stubEvent(eventId, Instant.now().plus(Duration.ofDays(7)));
        stubSeat("hold", eventId, held());
        REMOTE.stubFor(post(urlEqualTo("/pay")).willReturn(okJson("{\"success\":true}")));
        stubSeat("confirm", eventId, okJson("{\"status\":\"SOLD\",\"reservationId\":" + eventId + "}"));
        stubSeat("cancel", eventId, okJson("{\"status\":\"FREE\"}"));
    }

    static void stubSeat(String operation, long eventId, ResponseDefinitionBuilder answer) {
        REMOTE.stubFor(seatCall(operation, eventId).willReturn(answer));
    }

    static void stubPay(ResponseDefinitionBuilder answer) {
        REMOTE.stubFor(post(urlEqualTo("/pay")).willReturn(answer));
    }

    static ResponseDefinitionBuilder held() {
        long expiresAt = Instant.now().plus(Duration.ofMinutes(30)).toEpochMilli();
        return okJson("{\"status\":\"HELD\",\"holdExpiresAt\":" + expiresAt + "}");
    }

    static ResponseDefinitionBuilder error(int status, int code) {
        return aResponse().withStatus(status).withHeader("Content-Type", "application/json")
                          .withBody("{\"success\":false,\"errorCode\":" + code + "}");
    }

    static MappingBuilder seatCall(String operation, long eventId) {
        return post(urlEqualTo("/" + operation + "/event/" + eventId + "/seat/" + SEAT));
    }

    static int calls(String url) {
        return REMOTE.findAll(postRequestedFor(urlEqualTo(url))).size();
    }

    static void awaitCall(String url) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (calls(url) == 0 && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
    }

    Answer reserve(long eventId, long userId, String cardId) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(post(RESERVE_PATH, eventId, SEAT)
                                                               .header("x-user-token", "token-" + userId)
                                                               .param("userid", String.valueOf(userId))
                                                               .param("cardid", cardId))
                                                  .andReturn().getResponse();
        return new Answer(response.getStatus(), MAPPER.readTree(response.getContentAsString(StandardCharsets.UTF_8)));
    }

    String status(String transactionId) {
        List<String> rows = jdbcTemplate.queryForList("SELECT STATUS FROM RESERVATION WHERE TRANSACTION_ID = ?",
                                                      String.class, transactionId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    List<String> history(String transactionId) {
        return jdbcTemplate.queryForList("SELECT CONCAT_WS('|', IFNULL(FROM_STATUS, 'null'), TO_STATUS, REASON) "
                                         + "FROM RESERVATION_HISTORY WHERE TRANSACTION_ID = ? ORDER BY ID", String.class,
                                         transactionId);
    }

    int locks(long eventId) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM RESERVATION_LOCK WHERE EVENT_ID = ?", Integer.class, eventId);
    }
}
