package hu.otp.ticket.service.ticket.api.it;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.matching.RequestPatternBuilder;
import org.junit.jupiter.api.BeforeEach;

// NOTE: rows are written directly where a request cannot reach the state (crash, manual change); they start older than
// RECONCILER_MIN_AGE
abstract class ReconcilerSupport extends StubbedRemoteSupport {

    static final String VOID = "/pay/[^/]+/void";

    static final String REFUND = "/pay/[^/]+/refund";

    @BeforeEach
    void startWithoutReservations() {
        jdbcTemplate.update("DELETE FROM RESERVATION");
        jdbcTemplate.update("DELETE FROM RESERVATION_LOCK");
        jdbcTemplate.update("DELETE FROM RESERVATION_HISTORY");
    }

    static void stubPaymentStatus(String status) {
        REMOTE.stubFor(get(urlPathMatching("/pay/[^/]+")).willReturn(okJson("{\"status\":\"" + status + "\"}")));
    }

    static void stubVoid(ResponseDefinitionBuilder answer) {
        REMOTE.stubFor(post(urlPathMatching(VOID)).willReturn(answer));
    }

    static void stubRefund(ResponseDefinitionBuilder answer) {
        REMOTE.stubFor(post(urlPathMatching(REFUND)).willReturn(answer));
    }

    static int coreCalls(String pathPattern) {
        return REMOTE.findAll(postRequestedFor(urlPathMatching(pathPattern))).size();
    }

    static RequestPatternBuilder seatCallRequest(String operation, long eventId) {
        return postRequestedFor(urlEqualTo("/" + operation + "/event/" + eventId + "/seat/" + SEAT));
    }

    String insertRow(long eventId, String status, int attempts) {
        String transactionId = "rc-" + eventId;
        jdbcTemplate.update("INSERT INTO RESERVATION (EVENT_ID, SEAT_CODE, USER_ID, CARD_ID, AMOUNT, CURRENCY, EVENT_NAME, "
                            + "TRANSACTION_ID, STATUS, HOLD_EXPIRES_AT, ATTEMPTS, CREATED_AT, UPDATED_AT) VALUES (?, ?, 2000, "
                            + "'C0002', 2000, 'HUF', ?, ?, ?, NOW(3) + INTERVAL 20 MINUTE, ?, NOW(3) - INTERVAL 10 MINUTE, "
                            + "NOW(3) - INTERVAL 10 MINUTE)", eventId, SEAT, "Event " + eventId, transactionId, status,
                            attempts);
        return transactionId;
    }

    void insertLock(long eventId, String transactionId) {
        jdbcTemplate.update("INSERT INTO RESERVATION_LOCK (EVENT_ID, USER_ID, TRANSACTION_ID, CREATED_AT) "
                            + "VALUES (?, 2000, ?, NOW() - INTERVAL 10 MINUTE)", eventId, transactionId);
    }

    void insertHistory(long eventId, String transactionId, String reason) {
        jdbcTemplate.update("INSERT INTO RESERVATION_HISTORY (TRANSACTION_ID, EVENT_ID, SEAT_CODE, USER_ID, FROM_STATUS, "
                            + "TO_STATUS, REASON) VALUES (?, ?, ?, 2000, 'HELD', 'CANCELLING', ?)", transactionId, eventId,
                            SEAT, reason);
    }

    // NOTE: moves the row and its lock past RECONCILER_MIN_AGE instead of waiting for it
    void age(String transactionId) {
        jdbcTemplate.update("UPDATE RESERVATION SET UPDATED_AT = NOW(3) - INTERVAL 10 MINUTE WHERE TRANSACTION_ID = ?",
                            transactionId);
        jdbcTemplate.update("UPDATE RESERVATION_LOCK SET CREATED_AT = NOW() - INTERVAL 10 MINUTE WHERE TRANSACTION_ID = ?",
                            transactionId);
    }

    List<String> lastTransitions(String transactionId, int count) {
        List<String> rows = history(transactionId);
        return rows.subList(Math.max(0, rows.size() - count), rows.size());
    }

    int attempts(String transactionId) {
        return jdbcTemplate.queryForObject("SELECT ATTEMPTS FROM RESERVATION WHERE TRANSACTION_ID = ?", Integer.class,
                                           transactionId);
    }

    // NOTE: I10: no row waits in a non-terminal status and no purchase lock remains while the stubs answer
    void assertNothingOpen() {
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM RESERVATION WHERE STATUS <> 'CONFIRMED'",
                                                    Integer.class));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM RESERVATION_LOCK", Integer.class));
    }
}
