package hu.otp.partner.it;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import hu.otp.partner.hold.HoldExpiryJob;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@AutoConfigureMockMvc
class SeatHoldScenarioIT extends PartnerIntegrationTest {

    static final long STARTED_EVENT = 1L;

    static final long EVENT_IN_7_DAYS = 2L;

    static final long EVENT_IN_14_DAYS = 3L;

    static final long EVENT_IN_21_DAYS = 4L;

    static final long EVENT_IN_28_DAYS = 5L;

    static final JsonMapper JSON = JsonMapper.builder().build();

    private final Caller ticketApi = new Caller("TICKET-API", "test-partner-key");

    private final Caller otherReseller = new Caller("OTHER-RESELLER", "other-test-key");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private HoldExpiryJob expiryJob;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void holdShouldBeIdempotentAndConfirmShouldSellItOnceWithOneHistoryRowEach() throws Exception {
        free(EVENT_IN_21_DAYS, "S1");

        Answer first = ticketApi.hold(EVENT_IN_21_DAYS, "s1", "happy-tx");
        Answer repeat = ticketApi.hold(EVENT_IN_21_DAYS, "S1", "happy-tx");
        boolean reservedWhileHeld = reserved(EVENT_IN_21_DAYS, "S1");
        Answer sold = ticketApi.confirm(EVENT_IN_21_DAYS, "S1", "happy-tx");
        Answer soldAgain = ticketApi.confirm(EVENT_IN_21_DAYS, "S1", "happy-tx");
        final Answer holdAfterSale = ticketApi.hold(EVENT_IN_21_DAYS, "S1", "happy-tx");

        first.assertStatus(200, "HELD");
        assertEquals(first.body().get("holdExpiresAt").asLong(), repeat.body().get("holdExpiresAt").asLong());
        assertTrue(reservedWhileHeld);
        sold.assertStatus(200, "SOLD");
        long reservationId = sold.body().get("reservationId").asLong();
        assertEquals(reservationId, soldAgain.body().get("reservationId").asLong());
        assertEquals(reservationId, holdAfterSale.body().get("reservationId").asLong());
        assertEquals(List.of("HOLD|TICKET-API|held until", "CONFIRM|TICKET-API|sold"), history("happy-tx"));
        assertTrue(reserved(EVENT_IN_21_DAYS, "S1"));
    }

    @Test
    void holdShouldExpireAfterTheConfiguredDurationOnTheDatabaseClock() throws Exception {
        free(EVENT_IN_21_DAYS, "S2");

        Answer held = ticketApi.hold(EVENT_IN_21_DAYS, "S2", "duration-tx");

        long expectedMillis = jdbcTemplate.queryForObject("SELECT UNIX_TIMESTAMP() + 1800", Long.class) * 1000L;
        assertEquals(expectedMillis, held.body().get("holdExpiresAt").asLong(), 2000L);
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM TICKET T JOIN SEAT S ON S.ID = T.SEAT_ID WHERE T.EVENT_ID = 4 "
                + "AND S.SEAT_CODE = 'S2' AND T.HOLD_EXPIRES_AT <= NOW() + INTERVAL 1795 SECOND", Integer.class));
    }

    @Test
    void s4ShouldRejectHoldOfSeatSoldByAnotherResellerAndRecordIt() throws Exception {
        free(EVENT_IN_28_DAYS, "S1");
        otherReseller.hold(EVENT_IN_28_DAYS, "S1", "s4-tx-old").assertStatus(200, "HELD");
        otherReseller.confirm(EVENT_IN_28_DAYS, "S1", "s4-tx-old").assertStatus(200, "SOLD");

        Answer rejected = ticketApi.hold(EVENT_IN_28_DAYS, "S1", "s4-tx");

        rejected.assertError(422, 90010);
        assertEquals(List.of("HOLD_REJECTED|TICKET-API|seat sold"), history("s4-tx"));
        assertEquals("s4-tx-old", soldTx(EVENT_IN_28_DAYS, "S1"));
    }

    @Test
    void s19ShouldRejectHoldOfSeatHeldByAnotherTransaction() throws Exception {
        free(EVENT_IN_28_DAYS, "S2");
        otherReseller.hold(EVENT_IN_28_DAYS, "S2", "s19-tx-other").assertStatus(200, "HELD");

        Answer rejected = ticketApi.hold(EVENT_IN_28_DAYS, "S2", "s19-tx");

        rejected.assertError(422, 90010);
        assertEquals(List.of("HOLD_REJECTED|TICKET-API|seat held by another transaction"), history("s19-tx"));
    }

    @Test
    void seatsSoldBeforeTheMigrationShouldStaySold() throws Exception {
        Answer rejected = ticketApi.hold(EVENT_IN_7_DAYS, "S2", "legacy-check-tx");

        rejected.assertError(422, 90010);
        assertEquals("legacy-21", soldTx(EVENT_IN_7_DAYS, "S2"));
        assertEquals(List.of("HOLD_REJECTED|TICKET-API|seat sold"), history("legacy-check-tx"));
    }

    @Test
    void s18ExpiryJobFirstShouldClearTheHoldAndTheLateConfirmShouldSellTheFreeSeat() throws Exception {
        free(EVENT_IN_14_DAYS, "S1");
        ticketApi.hold(EVENT_IN_14_DAYS, "S1", "s18-expiry-first").assertStatus(200, "HELD");
        expireNow(EVENT_IN_14_DAYS, "S1");

        runExpiryJobUntil(() -> history("s18-expiry-first").size() == 2);
        Answer confirmed = ticketApi.confirm(EVENT_IN_14_DAYS, "S1", "s18-expiry-first");

        confirmed.assertStatus(200, "SOLD");
        assertEquals(List.of("HOLD|TICKET-API|held until", "EXPIRE|EXPIRY_JOB|hold expired at",
                             "CONFIRM|TICKET-API|sold from free seat"), history("s18-expiry-first"));
    }

    @Test
    void s18ConfirmFirstShouldMakeTheExpiryJobSkipTheRowAndSellAfterHoldExpiry() throws Exception {
        free(EVENT_IN_14_DAYS, "S2");
        ticketApi.hold(EVENT_IN_14_DAYS, "S2", "s18-confirm-first").assertStatus(200, "HELD");
        expireNow(EVENT_IN_14_DAYS, "S2");

        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread confirmLock = Thread.ofVirtual().start(() -> lockRow(EVENT_IN_14_DAYS, "S2", locked, release));
        assertTrue(locked.await(10, TimeUnit.SECONDS));
        expiryJob.expireHolds();
        release.countDown();
        confirmLock.join();
        Answer confirmed = ticketApi.confirm(EVENT_IN_14_DAYS, "S2", "s18-confirm-first");
        expiryJob.expireHolds();

        confirmed.assertStatus(200, "SOLD");
        assertEquals(List.of("HOLD|TICKET-API|held until", "CONFIRM|TICKET-API|sold after hold expiry"),
                     history("s18-confirm-first"));
    }

    @Test
    void s26ShouldRejectConfirmOfFreeSeatAndHoldAfterTheEventStarted() throws Exception {
        free(STARTED_EVENT, "S2");

        Answer hold = ticketApi.hold(STARTED_EVENT, "S2", "s26-tx");
        Answer confirm = ticketApi.confirm(STARTED_EVENT, "S2", "s26-tx");

        hold.assertError(422, 90090);
        confirm.assertError(422, 90090);
        assertEquals(List.of("CONFIRM_REJECTED|TICKET-API|event started"), history("s26-tx"));
        assertNull(soldTx(STARTED_EVENT, "S2"));
    }

    @Test
    void s27AnotherResellerWithAnEqualTransactionIdShouldNeitherCancelNorConfirm() throws Exception {
        free(EVENT_IN_14_DAYS, "S4");
        ticketApi.hold(EVENT_IN_14_DAYS, "S4", "s27-shared-tx").assertStatus(200, "HELD");

        Answer cancel = otherReseller.cancel(EVENT_IN_14_DAYS, "S4", "s27-shared-tx", "steal");
        Answer confirm = otherReseller.confirm(EVENT_IN_14_DAYS, "S4", "s27-shared-tx");
        Answer own = ticketApi.confirm(EVENT_IN_14_DAYS, "S4", "s27-shared-tx");

        cancel.assertStatus(200, "NOTHING_TO_CANCEL");
        confirm.assertError(422, 90010);
        own.assertStatus(200, "SOLD");
        assertEquals(List.of("HOLD|TICKET-API|held until",
                             "CONFIRM_REJECTED|OTHER-RESELLER|seat held by another transaction",
                             "CONFIRM|TICKET-API|sold"), history("s27-shared-tx"));
    }

    @Test
    void s29CancelOfOwnSaleShouldBeRefusedWithoutHistory() throws Exception {
        free(EVENT_IN_14_DAYS, "S5");
        ticketApi.hold(EVENT_IN_14_DAYS, "S5", "s29-tx").assertStatus(200, "HELD");
        ticketApi.confirm(EVENT_IN_14_DAYS, "S5", "s29-tx").assertStatus(200, "SOLD");

        Answer cancel = ticketApi.cancel(EVENT_IN_14_DAYS, "S5", "s29-tx", "payment rejected 10101");

        cancel.assertError(409, 90011);
        assertEquals(List.of("HOLD|TICKET-API|held until", "CONFIRM|TICKET-API|sold"), history("s29-tx"));
        assertEquals("s29-tx", soldTx(EVENT_IN_14_DAYS, "S5"));
    }

    @Test
    void cancelShouldReleaseOwnHoldOnceWithTheCallersReason() throws Exception {
        free(EVENT_IN_7_DAYS, "S3");
        ticketApi.hold(EVENT_IN_7_DAYS, "S3", "cancel-tx").assertStatus(200, "HELD");

        Answer cancelled = ticketApi.cancel(EVENT_IN_7_DAYS, "S3", "cancel-tx", "payment rejected 10101");
        Answer again = ticketApi.cancel(EVENT_IN_7_DAYS, "S3", "cancel-tx", "payment rejected 10101");

        cancelled.assertStatus(200, "FREE");
        again.assertStatus(200, "NOTHING_TO_CANCEL");
        assertFalse(reserved(EVENT_IN_7_DAYS, "S3"));
        assertEquals(List.of("HOLD|TICKET-API|held until", "CANCEL|TICKET-API|payment rejected 10101"),
                     history("cancel-tx"));
    }

    @Test
    void removedReserveShouldBeUnknownAndSellNothing() throws Exception {
        free(EVENT_IN_7_DAYS, "S5");

        Answer answer = ticketApi.reserve(EVENT_IN_7_DAYS, "S5");

        assertEquals(404, answer.status());
        assertFalse(reserved(EVENT_IN_7_DAYS, "S5"));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM TICKET_HISTORY WHERE EVENT_ID = 2 AND SEAT_CODE = 'S5'",
                                                    Integer.class));
    }

    @Test
    void parallelHoldsOfOneSeatShouldLetExactlyOneTransactionWin() throws Exception {
        free(EVENT_IN_28_DAYS, "S3");
        List<Callable<Answer>> holds = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String transactionId = "parallel-hold-" + i;
            holds.add(() -> ticketApi.hold(EVENT_IN_28_DAYS, "S3", transactionId));
        }

        List<Answer> answers = runAtOnce(holds);

        assertEquals(1, answers.stream().filter(answer -> answer.status() == 200).count());
        answers.stream().filter(answer -> answer.status() != 200).forEach(answer -> answer.assertError(422, 90010));
        assertEquals(1, countHistory("parallel-hold-%", "HOLD"));
        assertEquals(7, countHistory("parallel-hold-%", "HOLD_REJECTED"));
    }

    @Test
    void parallelHoldAndConfirmOfAnotherTransactionShouldLetExactlyOneWin() throws Exception {
        free(EVENT_IN_28_DAYS, "S4");

        List<Answer> answers = runAtOnce(List.of(() -> ticketApi.hold(EVENT_IN_28_DAYS, "S4", "race-hold"),
                                                 () -> otherReseller.confirm(EVENT_IN_28_DAYS, "S4", "race-confirm")));

        assertEquals(1, answers.stream().filter(answer -> answer.status() == 200).count());
        answers.stream().filter(answer -> answer.status() != 200).forEach(answer -> answer.assertError(422, 90010));
        assertEquals(1, countHistory("race-%", "HOLD") + countHistory("race-%", "CONFIRM"));
        assertEquals(1, countHistory("race-%", "HOLD_REJECTED") + countHistory("race-%", "CONFIRM_REJECTED"));
    }

    private int countHistory(String transactionPattern, String action) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM TICKET_HISTORY WHERE TRANSACTION_ID LIKE ? AND ACTION = ?",
                                           Integer.class, transactionPattern, action);
    }

    private static List<Answer> runAtOnce(List<Callable<Answer>> calls) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(calls.size())) {
            List<Future<Answer>> futures = new ArrayList<>();
            for (Callable<Answer> call : calls) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
            List<Answer> answers = new ArrayList<>();
            for (Future<Answer> future : futures) {
                answers.add(future.get());
            }
            return answers;
        }
    }

    private void free(long eventId, String seatCode) {
        jdbcTemplate.update("UPDATE TICKET SET HOLD_CALLER = NULL, HOLD_TX_ID = NULL, HOLD_EXPIRES_AT = NULL, "
                            + "SOLD_CALLER = NULL, SOLD_TX_ID = NULL, RESERVATION_ID = NULL WHERE ID = ?",
                            ticketId(eventId, seatCode));
    }

    private void expireNow(long eventId, String seatCode) {
        jdbcTemplate.update("UPDATE TICKET SET HOLD_EXPIRES_AT = NOW() - INTERVAL 1 SECOND WHERE ID = ?",
                            ticketId(eventId, seatCode));
    }

    private Long ticketId(long eventId, String seatCode) {
        return jdbcTemplate.queryForObject("SELECT T.ID FROM TICKET T JOIN SEAT S ON S.ID = T.SEAT_ID "
                                           + "WHERE T.EVENT_ID = ? AND S.SEAT_CODE = ?", Long.class, eventId, seatCode);
    }

    private String soldTx(long eventId, String seatCode) {
        return jdbcTemplate.queryForObject("SELECT SOLD_TX_ID FROM TICKET WHERE ID = ?", String.class,
                                           ticketId(eventId, seatCode));
    }

    // NOTE: T-31: ShedLock skips a direct call while a scheduled round holds the lock, or while a clock step of the Docker
    // VM keeps LOCK_UNTIL in the future; the call is repeated until the round ran
    private void runExpiryJobUntil(BooleanSupplier done) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        expiryJob.expireHolds();
        while (!done.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, "no expiry round ran within 5 s");
            Thread.sleep(100);
            expiryJob.expireHolds();
        }
    }

    private List<String> history(String transactionId) {
        return jdbcTemplate.queryForList("SELECT CONCAT(ACTION, '|', CALLER, '|', REASON) FROM TICKET_HISTORY "
                                         + "WHERE TRANSACTION_ID = ? ORDER BY ID", String.class, transactionId)
                           .stream()
                           .map(row -> row.replaceAll(" (until|at) \\S+$", " $1"))
                           .toList();
    }

    private boolean reserved(long eventId, String seatCode) throws Exception {
        String body = mockMvc.perform(get("/getEvent/{id}", eventId).headers(ticketApi.headers()))
                             .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        for (JsonNode seat : JSON.readTree(body).get("data").get("seats")) {
            if (seatCode.equals(seat.get("id").asString())) {
                return seat.get("reserved").asBoolean();
            }
        }
        throw new IllegalStateException("No seat " + seatCode);
    }

    private void lockRow(long eventId, String seatCode, CountDownLatch locked, CountDownLatch release) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            Long ticketId = ticketId(eventId, seatCode);
            jdbcTemplate.queryForObject("SELECT ID FROM TICKET WHERE ID = ? FOR UPDATE", Long.class, ticketId);
            locked.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
    }

    record Answer(int status, JsonNode body) {

        void assertStatus(int expectedStatus, String ticketStatus) {
            assertEquals(expectedStatus, status, body.toString());
            assertEquals(ticketStatus, body.get("status").asString());
        }

        void assertError(int expectedStatus, int errorCode) {
            assertEquals(expectedStatus, status, body.toString());
            assertFalse(body.get("success").asBoolean());
            assertEquals(errorCode, body.get("errorCode").asInt());
        }
    }

    final class Caller {

        private final String name;

        private final String key;

        Caller(String name, String key) {
            this.name = name;
            this.key = key;
        }

        HttpHeaders headers() {
            HttpHeaders headers = new HttpHeaders();
            headers.add("x-api-name", name);
            headers.add("x-api-key", key);
            return headers;
        }

        Answer hold(long eventId, String seatCode, String transactionId) throws Exception {
            return send(operation("hold", eventId, seatCode, transactionId));
        }

        Answer confirm(long eventId, String seatCode, String transactionId) throws Exception {
            return send(operation("confirm", eventId, seatCode, transactionId));
        }

        Answer cancel(long eventId, String seatCode, String transactionId, String reason) throws Exception {
            String body = "{\"reason\":\"" + reason + "\"}";
            return send(operation("cancel", eventId, seatCode, transactionId).contentType(MediaType.APPLICATION_JSON)
                                                                             .content(body));
        }

        Answer reserve(long eventId, String seatCode) throws Exception {
            return send(post("/reserve/event/{eventId}/seat/{seatId}", eventId, seatCode).headers(headers()));
        }

        private MockHttpServletRequestBuilder operation(String operation, long eventId, String seatCode,
                                                        String transactionId) {
            return post("/" + operation + "/event/{eventId}/seat/{seatCode}", eventId, seatCode)
                    .headers(headers()).header("x-transaction-id", transactionId);
        }

        private Answer send(MockHttpServletRequestBuilder request) throws Exception {
            MockHttpServletResponse response = mockMvc.perform(request).andReturn().getResponse();
            return new Answer(response.getStatus(), JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8)));
        }
    }
}
