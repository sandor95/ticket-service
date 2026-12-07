package hu.otp.ticket.service.core.api.it;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

// NOTE: the scenarios of specs/feat-01-reservation/scenarios.md that core-api settles alone (phase P1); every
// scenario uses its own cards or transaction ids, so the order of the tests does not matter
@AutoConfigureMockMvc
class PaymentScenarioIT extends IntegrationTestSupport {

    private static final String TOKEN_1000 =
            "dGVzenQuYWxhZGFyQG90cG1vYmlsLmNvbSYxMDAwJkY2N0MyQkNCRkNGQTMwRkNDQjM2RjcyRENBMjJBODE3";

    private static final String TOKEN_2000 =
            "dGVzenQuYmVuZWRla0BvdHBtb2JpbC5jb20mMjAwMCZGQURERkVBNTYyRjNDOTE0RENDODE5NTY2ODJEQjBGQw==";

    private static final String TOKEN_3000 =
            "dGVzenQuY2VjaWxpYUBvdHBtb2JpbC5jb20mMzAwMCZFNjg1NjA4NzJCREIyREYyRkZFN0FEQzA5MTc1NTM3OA==";

    private static final String TOKEN_12000 =
            "dGVzenQuZG9tb3RvckBvdHBtb2JpbC5jb20mMTIwMDAmTEJVVzcwQjBIOUVSWlpZMVBJVEhPRTJVNzJXVTlYWVU=";

    private static final String TOKEN_20000 =
            "dGVzenQuZXJpa2FAb3RwbW9iaWwuY29tJjIwMDAwJkRNUEFHT0xPUVo3SlBYV0RLTUozTEVXVkVWMlYzMTZR";

    private static final String TOKEN_5500 = "aW5rYWJiLmhhZ3lqdWstbWktYS10ZWxqZXMubmV2ZUBvdHBtb2JpbC5jb20mNTUwMCZDWVBB"
                                             + "MFZBUkkyWU1XWkgwWlpGREdYM0ZWWkZOM1RaRw==";

    private static final Payer USER_1000_OWN_CARD = new Payer(1000L, TOKEN_1000, "C0001");

    private static final Payer USER_2000_OTHERS_CARD = new Payer(2000L, TOKEN_2000, "C0003");

    private static final Payer USER_3000 = new Payer(3000L, TOKEN_3000, "C0003");

    private static final Payer USER_12000 = new Payer(12000L, TOKEN_12000, "C0004");

    private static final Payer USER_20000 = new Payer(20000L, TOKEN_20000, "C0005");

    private static final Payer USER_5500 = new Payer(5500L, TOKEN_5500, "C0006");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void s2ShouldStoreRejectionAndReplayItWhenBalanceIsTooLow() throws Exception {
        final long before = balance("C0001");

        Answer first = pay(USER_1000_OWN_CARD, 2000L, "s2-tx");
        Answer replay = pay(USER_1000_OWN_CARD, 2000L, "s2-tx");

        first.assertPayment(400, false, 10101);
        replay.assertPayment(400, false, 10101);
        assertEquals(before, balance("C0001"));
        status("s2-tx").assertStatus(200, "REJECTED", 10101);
        assertEquals(0, lockCount("s2-tx"));
        assertEquals(1, paymentRows("s2-tx"));
    }

    @Test
    void s3ShouldStoreRejectionAndReplayItWhenCardBelongsToAnotherUser() throws Exception {
        final long before = balance("C0003");

        Answer first = pay(USER_2000_OTHERS_CARD, 2000L, "s3-tx");
        Answer replay = pay(USER_2000_OTHERS_CARD, 2000L, "s3-tx");

        first.assertPayment(400, false, 10100);
        replay.assertPayment(400, false, 10100);
        assertEquals(before, balance("C0003"));
        status("s3-tx").assertStatus(200, "REJECTED", 10100);
        assertEquals(0, lockCount("s3-tx"));
    }

    @Test
    void s7ShouldNeverDebitWhenLatePaymentArrivesAfterVoid() throws Exception {
        final long before = balance("C0003");
        status("s7-tx").assertStatus(200, "NOT_FOUND", null);

        Answer voided = voidPayment("s7-tx");
        Answer latePayment = pay(USER_3000, 2000L, "s7-tx");
        Answer voidAgain = voidPayment("s7-tx");
        Answer refund = refund("s7-tx");

        voided.assertStatus(200, "VOIDED", null);
        latePayment.assertPayment(409, false, 10107);
        voidAgain.assertStatus(200, "VOIDED", null);
        refund.assertStatus(409, "VOIDED", null);
        assertEquals(before, balance("C0003"));
        assertEquals(1, paymentRows("s7-tx"));
    }

    @Test
    void s22ShouldRefuseSecondPaymentOfTheCardWithoutStoringItWhileTheFirstRuns() throws Exception {
        final long before = balance("C0004");
        insertLock("s22-first", "C0004", 12000L, 60);

        Answer second = pay(USER_12000, 1000L, "s22-second");

        second.assertPayment(409, false, 10110);
        assertEquals(0, paymentRows("s22-second"));
        status("s22-second").assertStatus(200, "NOT_FOUND", null);
        assertEquals(before, balance("C0004"));

        jdbcTemplate.update("DELETE FROM PAYMENT_LOCK WHERE TRANSACTION_ID = 's22-first'");
        Answer retry = pay(USER_12000, 1000L, "s22-second");

        retry.assertPayment(200, true, null);
        assertEquals(before - 1000L, balance("C0004"));
        assertEquals(0, lockCount("s22-second"));
    }

    @Test
    void s22ShouldDebitOnlyAcceptedPaymentsWhenPaymentsOfOneCardRunAtOnce() throws Exception {
        final long before = balance("C0004");
        List<Callable<Answer>> payments = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String transactionId = "s22-parallel-" + i;
            payments.add(() -> pay(USER_12000, 100L, transactionId));
        }

        List<Answer> answers = runAtOnce(payments);

        long accepted = answers.stream().filter(answer -> answer.status() == 200).count();
        assertTrue(accepted >= 1);
        answers.stream().filter(answer -> answer.status() != 200).forEach(answer -> answer.assertPayment(409, false, 10110));
        assertEquals(before - accepted * 100L, balance("C0004"));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM PAYMENT_LOCK WHERE TRANSACTION_ID LIKE 's22-parallel-%'", Integer.class));
    }

    @Test
    void i8ShouldDebitOnceWhenOneTransactionIsSentManyTimesAtOnce() throws Exception {
        final long before = balance("C0005");
        List<Callable<Answer>> payments = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            payments.add(() -> pay(USER_20000, 100L, "i8-tx"));
        }

        List<Answer> answers = runAtOnce(payments);
        Answer replay = pay(USER_20000, 100L, "i8-tx");

        assertTrue(answers.stream().anyMatch(answer -> answer.status() == 200));
        answers.stream().filter(answer -> answer.status() != 200).forEach(answer -> answer.assertPayment(409, false, 10109));
        replay.assertPayment(200, true, null);
        assertEquals(before - 100L, balance("C0005"));
        assertEquals(1, paymentRows("i8-tx"));
        assertEquals(0, lockCount("i8-tx"));
    }

    @Test
    void s23ShouldTakeOverExpiredLockAndVoidTheDeadPaymentWhenInstanceDied() throws Exception {
        final long before = balance("C0005");
        insertLock("s23-dead", "C0005", 20000L, 2);

        status("s23-dead").assertStatus(200, "IN_PROGRESS", null);
        voidPayment("s23-dead").assertStatus(409, "IN_PROGRESS", 10109);
        pay(USER_20000, 1000L, "s23-next").assertPayment(409, false, 10110);
        status("s23-next").assertStatus(200, "NOT_FOUND", null);

        awaitStatus("s23-dead", "NOT_FOUND");
        Answer takeover = pay(USER_20000, 1000L, "s23-next");
        Answer voided = voidPayment("s23-dead");
        Answer latePayment = pay(USER_20000, 1000L, "s23-dead");

        takeover.assertPayment(200, true, null);
        assertEquals(0, lockCount("s23-dead"));
        assertEquals(0, lockCount("s23-next"));
        voided.assertStatus(200, "VOIDED", null);
        latePayment.assertPayment(409, false, 10107);
        assertEquals(before - 1000L, balance("C0005"));
    }

    @Test
    void s28ShouldKeepBalanceExactWhenRefundComesFirst() throws Exception {
        final long before = balance("C0006");

        pay(USER_5500, 1000L, "s28-a1").assertPayment(200, true, null);
        refund("s28-a1").assertStatus(200, "REFUNDED", null);
        pay(USER_5500, 1000L, "s28-b1").assertPayment(200, true, null);

        assertEquals(before - 1000L, balance("C0006"));
    }

    @Test
    void s28ShouldKeepBalanceExactWhenPaymentComesFirst() throws Exception {
        final long before = balance("C0006");

        pay(USER_5500, 1000L, "s28-a2").assertPayment(200, true, null);
        pay(USER_5500, 1000L, "s28-b2").assertPayment(200, true, null);
        refund("s28-a2").assertStatus(200, "REFUNDED", null);
        Answer refundAgain = refund("s28-a2");
        Answer payAgain = pay(USER_5500, 1000L, "s28-a2");

        refundAgain.assertStatus(200, "REFUNDED", null);
        payAgain.assertPayment(409, false, 10108);
        status("s28-a2").assertStatus(200, "REFUNDED", null);
        assertEquals(before - 1000L, balance("C0006"));
    }

    @Test
    void s28ShouldKeepBalanceExactWhenRefundAndPaymentOfOneCardRunAtOnce() throws Exception {
        final long before = balance("C0006");
        for (int i = 0; i < 10; i++) {
            String refunded = "s28-parallel-a" + i;
            String paid = "s28-parallel-b" + i;
            pay(USER_5500, 1000L, refunded).assertPayment(200, true, null);

            List<Answer> answers = runAtOnce(List.of(() -> refund(refunded),
                                                     () -> pay(USER_5500, 1000L, paid)));

            answers.get(0).assertStatus(200, "REFUNDED", null);
            answers.get(1).assertPayment(200, true, null);
        }

        assertEquals(before - 10 * 1000L, balance("C0006"));
    }

    private Answer pay(Payer payer, Long amount, String transactionId) throws Exception {
        String body = """
                {"userId": %d, "cardId": "%s", "amount": %d, "currency": "HUF", "paymentTransactionId": "%s"}
                """.formatted(payer.userId(), payer.cardId(), amount, transactionId);
        return answer(mockMvc.perform(post("/pay").header("x-user-token", payer.token())
                                                  .contentType(MediaType.APPLICATION_JSON)
                                                  .content(body))
                             .andReturn().getResponse());
    }

    private Answer status(String transactionId) throws Exception {
        return answer(mockMvc.perform(get("/pay/" + transactionId)).andReturn().getResponse());
    }

    private Answer voidPayment(String transactionId) throws Exception {
        return answer(mockMvc.perform(post("/pay/" + transactionId + "/void")).andReturn().getResponse());
    }

    private Answer refund(String transactionId) throws Exception {
        return answer(mockMvc.perform(post("/pay/" + transactionId + "/refund")).andReturn().getResponse());
    }

    private void awaitStatus(String transactionId, String expected) throws Exception {
        long deadline = System.currentTimeMillis() + 15_000L;
        while (!status(transactionId).body().contains("\"status\":\"" + expected + "\"")) {
            assertTrue(System.currentTimeMillis() < deadline, transactionId + " never reached " + expected);
            Thread.sleep(200L);
        }
    }

    private static List<Answer> runAtOnce(List<Callable<Answer>> calls) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(calls.size());
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Answer>> futures = new ArrayList<>();
            for (Callable<Answer> call : calls) {
                futures.add(executor.submit(() -> startTogether(start, call)));
            }
            start.countDown();
            List<Answer> answers = new ArrayList<>();
            for (Future<Answer> future : futures) {
                answers.add(future.get());
            }
            return answers;
        } finally {
            executor.shutdownNow();
        }
    }

    private static Answer startTogether(CountDownLatch start, Callable<Answer> call) throws Exception {
        start.await();
        return call.call();
    }

    private void insertLock(String transactionId, String cardId, Long userId, int ttlSeconds) {
        jdbcTemplate.update("INSERT INTO PAYMENT_LOCK (CARD_ID, USER_ID, TRANSACTION_ID, CREATED_AT, EXPIRES_AT) "
                            + "VALUES (?, ?, ?, NOW(), NOW() + INTERVAL ? SECOND)", cardId, userId, transactionId, ttlSeconds);
    }

    // NOTE: longValueExact fails on a fractional balance, which the CHECK gate of ADR-0012 forbids
    private long balance(String cardId) {
        return jdbcTemplate.queryForObject("SELECT AMOUNT FROM BANK_CARD WHERE CARD_ID = ?", BigDecimal.class, cardId)
                           .longValueExact();
    }

    private int lockCount(String transactionId) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM PAYMENT_LOCK WHERE TRANSACTION_ID = ?", Integer.class,
                                           transactionId);
    }

    private int paymentRows(String transactionId) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM PAYMENT WHERE PAYMENT_TRANSACTION_ID = ?", Integer.class,
                                           transactionId);
    }

    private static Answer answer(MockHttpServletResponse response) throws Exception {
        return new Answer(response.getStatus(), response.getContentAsString(StandardCharsets.UTF_8));
    }

    private record Payer(Long userId, String token, String cardId) {
    }

    private record Answer(int status, String body) {

        void assertPayment(int expectedStatus, boolean success, Integer errorCode) {
            assertEquals(expectedStatus, status, body);
            assertTrue(body.contains("\"success\":" + success), body);
            assertTrue(body.contains("\"errorCode\":" + errorCode), body);
        }

        void assertStatus(int expectedStatus, String paymentStatus, Integer errorCode) {
            assertEquals(expectedStatus, status, body);
            assertTrue(body.contains("\"status\":\"" + paymentStatus + "\""), body);
            assertTrue(body.contains("\"errorCode\":" + errorCode), body);
        }
    }
}
