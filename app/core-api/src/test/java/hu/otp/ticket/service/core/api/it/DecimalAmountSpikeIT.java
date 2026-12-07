package hu.otp.ticket.service.core.api.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

// NOTE: T-29 spikes d and e on the target MySQL and Connector/J versions: the planned expand migration on a V2 schema,
// and how a service of the previous version reads the DECIMAL column into its Long or Integer field
class DecimalAmountSpikeIT extends IntegrationTestSupport {

    private static final String DATABASE = "CORE_DECIMAL_SPIKE_IT";

    private static final String WHOLE_CHECK = " CHECK (AMOUNT = TRUNCATE(AMOUNT, 0) AND AMOUNT <= 2147483647)";

    private static final List<String> EXPAND = List.of(
            "SET SESSION lock_wait_timeout = 30",
            "ALTER TABLE BANK_CARD MODIFY AMOUNT DECIMAL(19,4) NOT NULL COMMENT 'Actual amount', "
            + "ADD CONSTRAINT CK_BANK_CARD_AMOUNT_WHOLE" + WHOLE_CHECK,
            "ALTER TABLE PAYMENT MODIFY AMOUNT DECIMAL(19,4) NULL COMMENT 'Amount of the payment', "
            + "ADD CONSTRAINT CK_PAYMENT_AMOUNT_WHOLE" + WHOLE_CHECK);

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrateToV2AndExpand() throws SQLException {
        createDatabase();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url(DATABASE), "root", rootPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").target("2").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO USER (ID, NAME, EMAIL) VALUES (1, 'Spike User', 'spike@example.test')");
        jdbc.update("INSERT INTO BANK_CARD (USER_ID, CARD_ID, CARD_NUMBER, CVC, NAME, VALID_TO, AMOUNT, CURRENCY) "
                    + "VALUES (1, 'C1', '5299706965433676', 123, 'Spike User', '2099-12-01', 2147483647, 'HUF')");
        jdbc.update("INSERT INTO PAYMENT (USER_ID, CARD_ID, AMOUNT, CURRENCY, PAYMENT_TRANSACTION_ID, TRANSACTION_TIME) "
                    + "VALUES (1, 'C1', 1000, 'HUF', 'tx-paid', NOW()), (1, 'C1', NULL, 'HUF', 'tx-voided', NOW())");
        EXPAND.forEach(jdbc::execute);
    }

    @Test
    void shouldKeepEveryAmountWhenTheColumnsBecomeDecimal() {
        assertEquals(0, new BigDecimal("2147483647").compareTo(amount("SELECT AMOUNT FROM BANK_CARD WHERE CARD_ID = 'C1'")));
        assertEquals(0, new BigDecimal("1000").compareTo(amount(paymentAmount("tx-paid"))));
        assertNull(amount(paymentAmount("tx-voided")));
    }

    @Test
    void shouldKeepNullabilityAndCommentsWhenTheColumnsBecomeDecimal() {
        assertEquals(List.of("decimal(19,4)", "NO", "Actual amount"), column("BANK_CARD"));
        assertEquals(List.of("decimal(19,4)", "YES", "Amount of the payment"), column("PAYMENT"));
    }

    @Test
    void shouldRejectFractionalAmountWhileTheGateIsClosed() {
        DataAccessException failure = assertThrows(DataAccessException.class,
                () -> jdbc.update("UPDATE PAYMENT SET AMOUNT = 0.5 WHERE PAYMENT_TRANSACTION_ID = 'tx-paid'"));
        assertEquals(3819, ((SQLException) failure.getMostSpecificCause()).getErrorCode());
    }

    @Test
    void shouldRejectAmountAboveTheOldIntegerRangeWhileTheGateIsClosed() {
        assertThrows(DataAccessException.class,
                () -> jdbc.update("UPDATE BANK_CARD SET AMOUNT = AMOUNT + 1 WHERE CARD_ID = 'C1'"));
    }

    @Test
    void shouldReadWholeDecimalIntoLegacyLongAndIntegerFields() {
        assertEquals(List.of(1000L, 1000, 1000L, 1000), legacyReads("tx-paid"));
    }

    @Test
    void shouldShowHowLegacyFieldsReadFractionalDecimal() {
        jdbc.execute("CREATE TABLE FRACTION_PROBE (TRANSACTION_ID VARCHAR(20), AMOUNT DECIMAL(19,4))");
        jdbc.update("INSERT INTO FRACTION_PROBE VALUES ('tx-fraction', 1000.5)");
        assertEquals(List.of(1000L, 1000, 1000L, 1000), legacyReads("tx-fraction", "FRACTION_PROBE"));
    }

    private static List<Object> legacyReads(String transactionId) {
        return legacyReads(transactionId, "PAYMENT");
    }

    // NOTE: Hibernate reads a Long field with ResultSet.getLong and an Integer field with ResultSet.getInt
    private static List<Object> legacyReads(String transactionId, String table) {
        String idColumn = "PAYMENT".equals(table) ? "PAYMENT_TRANSACTION_ID" : "TRANSACTION_ID";
        return jdbc.queryForObject("SELECT AMOUNT FROM " + table + " WHERE " + idColumn + " = ?",
                                   (resultSet, row) -> List.of(resultSet.getLong(1), resultSet.getInt(1),
                                                               resultSet.getObject(1, Long.class),
                                                               resultSet.getObject(1, Integer.class)),
                                   transactionId);
    }

    private static String paymentAmount(String transactionId) {
        return "SELECT AMOUNT FROM PAYMENT WHERE PAYMENT_TRANSACTION_ID = '" + transactionId + "'";
    }

    private static BigDecimal amount(String query) {
        return jdbc.queryForObject(query, BigDecimal.class);
    }

    private static List<String> column(String table) {
        Map<String, Object> row = jdbc.queryForMap("SELECT COLUMN_TYPE, IS_NULLABLE, COLUMN_COMMENT FROM "
                                                   + "INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? "
                                                   + "AND COLUMN_NAME = 'AMOUNT'", DATABASE, table);
        return List.of(String.valueOf(row.get("COLUMN_TYPE")), String.valueOf(row.get("IS_NULLABLE")),
                       String.valueOf(row.get("COLUMN_COMMENT")));
    }

    private static void createDatabase() throws SQLException {
        try (Connection connection = DriverManager.getConnection(url(""), "root", rootPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + DATABASE);
            statement.execute("CREATE DATABASE " + DATABASE);
        }
    }

    private static String url(String database) {
        return "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(3306) + "/" + database
               + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true";
    }

    private static String rootPassword() {
        return MYSQL.getEnvMap().get("MYSQL_ROOT_PASSWORD");
    }
}
