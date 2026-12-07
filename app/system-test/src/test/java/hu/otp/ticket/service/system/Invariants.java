package hu.otp.ticket.service.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;

// NOTE: plan section 6 checked on the real databases once a scenario has settled; I7 is checked by the component tests
// (P3b), the answer rules I6 and I9 by assertAnswers
final class Invariants {

    private static final Map<String, Long> INITIAL_BALANCES = Map.of("C0001", 1000L, "C0002", 2000L, "C0003", 3000L);

    private final Data data;

    Invariants(Data data) {
        this.data = data;
    }

    void assertAll() {
        assertSeats();
        assertStatusesHaveHistory();
        assertBalances();
        assertSettled();
    }

    // NOTE: I1 to I4
    void assertSeats() {
        assertEquals(List.of(), data.partner.queryForList("SELECT TICKET_ID FROM TICKET_HISTORY WHERE ACTION = 'CONFIRM' "
                                                          + "GROUP BY TICKET_ID HAVING COUNT(DISTINCT TRANSACTION_ID) > 1",
                                                          Long.class), "I1: a seat sold to two transactions");
        assertEquals(List.of(), data.core.queryForList("SELECT PAYMENT_TRANSACTION_ID FROM PAYMENT WHERE STATUS = 'PAID'",
                                                       String.class).stream().filter(this::notSold).toList(),
                     "I2: money debited without a sale");
        assertEquals(0, count(data.partner, "SELECT COUNT(*) FROM TICKET WHERE HOLD_EXPIRES_AT < NOW() - INTERVAL 3 SECOND"),
                     "I3: a hold outlived its expiry");
        assertEquals(0, count(data.partner, "SELECT COUNT(*) FROM TICKET WHERE HOLD_CALLER = 'TICKET-API'"),
                     "I4: a settled purchase still holds a seat");
    }

    // NOTE: I10 to I12
    void assertSettled() {
        assertEquals(0, count(data.ticket, "SELECT COUNT(*) FROM RESERVATION WHERE STATUS <> 'CONFIRMED'"),
                     "I10: a reservation stays open");
        assertEquals(0, count(data.ticket, "SELECT COUNT(*) FROM RESERVATION_LOCK"), "I10: a purchase lock remains");
        assertEquals(0, count(data.core, "SELECT COUNT(*) FROM PAYMENT_LOCK WHERE EXPIRES_AT > NOW()"),
                     "I11: a payment lock remains");
        assertEquals(0, count(data.ticket, "SELECT COUNT(*) FROM (SELECT 1 FROM RESERVATION_HISTORY GROUP BY TRANSACTION_ID, "
                                           + "FROM_STATUS, TO_STATUS HAVING COUNT(*) > 1) t"), "I12: a transition written twice");
    }

    // NOTE: I6: success only for a CONFIRMED reservation; I9: no money kept after a definite failure
    void assertAnswers(Answer... answers) {
        for (Answer answer : answers) {
            String transactionId = answer.transactionId();
            if (answer.status() == 200) {
                assertEquals("CONFIRMED", data.status(transactionId), "I6: " + answer);
            } else if (answer.status() != 202 && transactionId != null) {
                assertNotEquals("PAID", data.payment(transactionId), "I9: " + answer);
            }
        }
    }

    private boolean notSold(String transactionId) {
        List<Long> events = data.ticket.queryForList("SELECT EVENT_ID FROM RESERVATION WHERE TRANSACTION_ID = ? "
                                                     + "AND STATUS = 'CONFIRMED'", Long.class, transactionId);
        return events.isEmpty() || !transactionId.equals(data.soldTo(events.get(0)));
    }

    // NOTE: I5: the last history row of every reservation names its status; every sale of the partner has its row
    void assertStatusesHaveHistory() {
        assertEquals(0, count(data.ticket, "SELECT COUNT(*) FROM RESERVATION r WHERE r.STATUS <> (SELECT h.TO_STATUS FROM "
                                           + "RESERVATION_HISTORY h WHERE h.TRANSACTION_ID = r.TRANSACTION_ID "
                                           + "ORDER BY h.ID DESC LIMIT 1)"), "I5: a status without its history row");
        assertEquals(0, count(data.partner, "SELECT COUNT(*) FROM TICKET t WHERE t.SOLD_TX_ID IS NOT NULL AND t.SOLD_TX_ID "
                                            + "NOT LIKE 'legacy-%' AND NOT EXISTS (SELECT 1 FROM TICKET_HISTORY h WHERE "
                                            + "h.TICKET_ID = t.ID AND h.ACTION = 'CONFIRM' AND h.TRANSACTION_ID = t.SOLD_TX_ID)"),
                     "I5: a sale without its history row");
    }

    // NOTE: I8 and I2: each card lost exactly the amounts of its payments that stay PAID
    void assertBalances() {
        INITIAL_BALANCES.forEach((card, initial) -> {
            BigDecimal paid = data.core.queryForObject("SELECT COALESCE(SUM(AMOUNT), 0) FROM PAYMENT WHERE CARD_ID = '"
                                                       + card + "' AND STATUS = 'PAID'", BigDecimal.class);
            BigDecimal balance = data.balance(card);
            assertEquals(0, BigDecimal.valueOf(initial).subtract(paid).compareTo(balance),
                         "I8: balance of " + card + ": " + balance + ", paid " + paid);
        });
    }

    private static long count(JdbcTemplate template, String sql) {
        return template.queryForObject(sql, Long.class);
    }
}
