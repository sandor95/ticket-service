package hu.otp.ticket.service.system;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

// NOTE: the four databases as the scenarios see them; the initial state of scenarios.md is restored before every test
final class Data {

    static final long E1 = 1;

    static final long E2 = 2;

    static final long E3 = 3;

    // NOTE: the ShedLock JDBC provider only updates a lock row it has inserted once; a deleted row would stop its job
    private static final String RELEASE_JOB_LOCKS = "UPDATE SHEDLOCK SET LOCK_UNTIL = NOW(3)";

    final JdbcTemplate ticket = template("TICKET_DEV");

    final JdbcTemplate core = template("CORE_DEV");

    final JdbcTemplate partner = template("PARTNER");

    final JdbcTemplate journal = template("JOURNAL_DEV");

    void reset() {
        ticket.update("DELETE FROM RESERVATION_HISTORY");
        ticket.update("DELETE FROM RESERVATION_LOCK");
        ticket.update("DELETE FROM RESERVATION");
        ticket.update(RELEASE_JOB_LOCKS);
        core.update("DELETE FROM PAYMENT_LOCK");
        core.update("DELETE FROM PAYMENT");
        core.update("UPDATE BANK_CARD SET AMOUNT = CASE CARD_ID WHEN 'C0001' THEN 1000 WHEN 'C0002' THEN 2000 "
                    + "WHEN 'C0003' THEN 3000 ELSE AMOUNT END");
        core.update("UPDATE TOKEN SET VALID_TO = NOW() + INTERVAL 90 MINUTE");
        partner.update("DELETE FROM TICKET_HISTORY");
        partner.update(RELEASE_JOB_LOCKS);
        partner.update("UPDATE TICKET SET RESERVATION_ID = NULL, HOLD_CALLER = NULL, HOLD_TX_ID = NULL, HOLD_EXPIRES_AT = NULL, "
                       + "SOLD_CALLER = NULL, SOLD_TX_ID = NULL WHERE SEAT_ID = 1 AND EVENT_ID IN (2, 3)");
        partner.update("UPDATE TICKET SET PRICE = 2000 WHERE SEAT_ID = 1 AND EVENT_ID = 2");
        journal.update("DELETE FROM JOURNAL");
    }

    void setPrice(long eventId, String price) {
        partner.update("UPDATE TICKET SET PRICE = ? WHERE SEAT_ID = 1 AND EVENT_ID = ?", new BigDecimal(price), eventId);
    }

    BigDecimal paidAmount(String transactionId) {
        return core.queryForObject("SELECT AMOUNT FROM PAYMENT WHERE PAYMENT_TRANSACTION_ID = ?", BigDecimal.class,
                                   transactionId);
    }

    // NOTE: E4 starts at T0 + 20 min; created by the scenario that uses it, so its start is relative to that T0
    long createE4() {
        partner.update("INSERT INTO EVENT (TITLE, LOCATION, START_TIME, END_TIME) VALUES ('E4', 'Budapest', "
                       + "NOW() + INTERVAL 20 SECOND, NOW() + INTERVAL 2 HOUR)");
        long eventId = partner.queryForObject("SELECT MAX(ID) FROM EVENT", Long.class);
        partner.update("INSERT INTO TICKET (PRICE, CURRENCY, EVENT_ID, SEAT_ID) VALUES (2000, 'HUF', ?, 1)", eventId);
        return eventId;
    }

    String status(String transactionId) {
        List<String> rows = ticket.queryForList("SELECT STATUS FROM RESERVATION WHERE TRANSACTION_ID = ?", String.class,
                                                transactionId);
        return rows.isEmpty() ? "deleted" : rows.get(0);
    }

    List<String> history(String transactionId) {
        return ticket.queryForList("SELECT CONCAT(COALESCE(FROM_STATUS, '-'), '>', TO_STATUS, '|', REASON) "
                                   + "FROM RESERVATION_HISTORY WHERE TRANSACTION_ID = ? ORDER BY ID", String.class,
                                   transactionId);
    }

    List<String> transitions(String transactionId) {
        return ticket.queryForList("SELECT CONCAT(COALESCE(FROM_STATUS, '-'), '>', TO_STATUS) FROM RESERVATION_HISTORY "
                                   + "WHERE TRANSACTION_ID = ? ORDER BY ID", String.class, transactionId);
    }

    List<String> transactions(long userId) {
        return ticket.queryForList("SELECT DISTINCT TRANSACTION_ID FROM RESERVATION_HISTORY WHERE USER_ID = ? ORDER BY 1",
                                   String.class, userId);
    }

    String payment(String transactionId) {
        List<String> rows = core.queryForList("SELECT STATUS FROM PAYMENT WHERE PAYMENT_TRANSACTION_ID = ?", String.class,
                                              transactionId);
        return rows.isEmpty() ? "none" : rows.get(0);
    }

    BigDecimal balance(String cardId) {
        return core.queryForObject("SELECT AMOUNT FROM BANK_CARD WHERE CARD_ID = ?", BigDecimal.class, cardId);
    }

    void assertBalance(String cardId, long expected) {
        assertBalance(cardId, BigDecimal.valueOf(expected));
    }

    void assertBalance(String cardId, BigDecimal expected) {
        BigDecimal actual = balance(cardId);
        assertEquals(0, expected.compareTo(actual), "balance of " + cardId + ": " + actual);
    }

    Map<String, Object> seat(long eventId) {
        return partner.queryForMap("SELECT HOLD_CALLER, HOLD_TX_ID, SOLD_CALLER, SOLD_TX_ID, RESERVATION_ID FROM TICKET "
                                   + "WHERE EVENT_ID = ? AND SEAT_ID = 1", eventId);
    }

    String soldTo(long eventId) {
        return (String) seat(eventId).get("SOLD_TX_ID");
    }

    String heldBy(long eventId) {
        return (String) seat(eventId).get("HOLD_TX_ID");
    }

    List<String> seatHistory(long eventId) {
        return partner.queryForList("SELECT CONCAT(ACTION, '|', CALLER, '|', COALESCE(TRANSACTION_ID, '-')) FROM TICKET_HISTORY "
                                    + "WHERE EVENT_ID = ? AND SEAT_CODE = 'S1' ORDER BY ID", String.class, eventId);
    }

    List<String> journal(String type) {
        return journal.queryForList("SELECT CONTENT FROM JOURNAL WHERE TYPE = ? ORDER BY ID", String.class, type);
    }

    int attempts(String transactionId) {
        return ticket.queryForObject("SELECT ATTEMPTS FROM RESERVATION WHERE TRANSACTION_ID = ?", Integer.class, transactionId);
    }

    // NOTE: right after a full second of the database clock, so the token is valid for one more second
    void expireTokenSoon(long userId) {
        Waits.until("the start of a second", Duration.ofSeconds(2),
                    () -> core.queryForObject("SELECT MICROSECOND(NOW(6))", Long.class) < 200_000);
        core.update("UPDATE TOKEN SET VALID_TO = NOW() + INTERVAL 1 SECOND WHERE USER_ID = ?", userId);
    }

    // NOTE: a state the scenario starts from, written as the services would have written it; due for the reconciler at once
    void insertReservation(String transactionId, User user, String status, int attempts) {
        ticket.update("INSERT INTO RESERVATION (EVENT_ID, SEAT_CODE, USER_ID, CARD_ID, AMOUNT, CURRENCY, EVENT_NAME, "
                      + "TRANSACTION_ID, STATUS, HOLD_EXPIRES_AT, ATTEMPTS, CREATED_AT, UPDATED_AT) VALUES (2, 'S1', ?, ?, "
                      + "2000, 'HUF', 'E2', ?, ?, NOW(3) + INTERVAL 1 SECOND, ?, NOW(3) - INTERVAL 5 MINUTE, "
                      + "NOW(3) - INTERVAL 5 MINUTE)", user.id(), user.card(), transactionId, status, attempts);
    }

    void insertTransition(String transactionId, User user, String transition, String reason) {
        String[] statuses = transition.split(">");
        ticket.update("INSERT INTO RESERVATION_HISTORY (TRANSACTION_ID, EVENT_ID, SEAT_CODE, USER_ID, FROM_STATUS, TO_STATUS, "
                      + "REASON) VALUES (?, 2, 'S1', ?, NULLIF(?, '-'), ?, ?)", transactionId, user.id(), statuses[0],
                      statuses[1], reason);
    }

    void insertPayment(String transactionId, User user, String status, Integer errorCode) {
        core.update("INSERT INTO PAYMENT (USER_ID, CARD_ID, AMOUNT, CURRENCY, PAYMENT_TRANSACTION_ID, ERROR_CODE, "
                    + "TRANSACTION_TIME, STATUS) VALUES (?, ?, 2000, 'HUF', ?, ?, NOW(), ?)", user.id(), user.card(),
                    transactionId, errorCode, status);
    }

    private static JdbcTemplate template(String database) {
        return new JdbcTemplate(new DriverManagerDataSource(Landscape.jdbcUrl(database), "DB_ADMIN", "DB_ADMIN_123"));
    }
}
