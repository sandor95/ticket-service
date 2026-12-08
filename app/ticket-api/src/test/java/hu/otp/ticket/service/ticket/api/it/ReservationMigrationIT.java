package hu.otp.ticket.service.ticket.api.it;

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
import java.util.stream.Stream;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class ReservationMigrationIT extends IntegrationTestSupport {

    private static final String DATABASE = "TICKET_UPGRADE_IT";

    private static final String DECIMAL_DATABASE = "TICKET_DECIMAL_IT";

    @Test
    void shouldKeepTheReservationsOfTheOldFlowAsConfirmedSales() throws SQLException {
        // given
        DriverManagerDataSource dataSource = createDatabase(DATABASE);
        migrate(dataSource, "1");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO RESERVATION (EVENT_ID, SEAT_CODE, USER_ID, TRANSACTION_ID, STATUS) "
                    + "VALUES (1, 'S1', 1000, 'old-flow-tx', 'NEW')");
        jdbc.update("INSERT INTO RESERVATION_LOCK (EVENT_ID, USER_ID, TRANSACTION_ID) VALUES (1, 1000, 'old-lock-tx')");

        // when
        migrate(dataSource, "latest");

        // then
        assertEquals(List.of("CONFIRMED", "0", "0", "null", "1", "1"), migratedRow(jdbc));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM RESERVATION_HISTORY", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM RESERVATION_LOCK WHERE TRANSACTION_ID = 'old-lock-tx'",
                                            Integer.class));
    }

    // NOTE: T-29 (ADR-0012): the V4 expand migration on a V3 schema with integer amounts
    @Test
    void shouldKeepReservationAmountsWhenTheColumnBecomesDecimal() throws SQLException {
        // given
        DriverManagerDataSource dataSource = createDatabase(DECIMAL_DATABASE);
        migrate(dataSource, "3");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO RESERVATION (EVENT_ID, SEAT_CODE, USER_ID, TRANSACTION_ID, STATUS, AMOUNT, CURRENCY) "
                    + "VALUES (1, 'S1', 1000, 'priced-tx', 'CONFIRMED', 2147483647, 'HUF'), "
                    + "(1, 'S2', 1000, 'unpriced-tx', 'CONFIRMED', NULL, NULL)");

        // when
        migrate(dataSource, "4");

        // then
        assertEquals(0, new BigDecimal("2147483647").compareTo(amount(jdbc, "priced-tx")));
        assertNull(amount(jdbc, "unpriced-tx"));
        assertEquals(List.of("decimal(19,4)", "YES", "Seat price from the pre-check"), amountColumn(jdbc));
        DataAccessException failure = assertThrows(DataAccessException.class, () -> jdbc.update(
                "UPDATE RESERVATION SET AMOUNT = 0.5 WHERE TRANSACTION_ID = 'priced-tx'"));
        assertEquals(3819, ((SQLException) failure.getMostSpecificCause()).getErrorCode());
    }

    // NOTE: T-29 step 11 (ADR-0012): the V5 gate release opens the column to fractional and large amounts
    @Test
    void shouldStoreFractionalAndLargeAmountsOnceTheGateIsOpen() throws SQLException {
        // given
        DriverManagerDataSource dataSource = createDatabase(DECIMAL_DATABASE);
        migrate(dataSource, "latest");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        // when
        jdbc.update("INSERT INTO RESERVATION (EVENT_ID, SEAT_CODE, USER_ID, TRANSACTION_ID, STATUS, AMOUNT, CURRENCY) "
                    + "VALUES (1, 'S1', 1000, 'fraction-tx', 'CONFIRMED', 1999.5, 'HUF'), "
                    + "(1, 'S2', 1000, 'large-tx', 'CONFIRMED', 9999999999999.5, 'HUF')");

        // then
        assertEquals(0, new BigDecimal("1999.5").compareTo(amount(jdbc, "fraction-tx")));
        assertEquals(0, new BigDecimal("9999999999999.5").compareTo(amount(jdbc, "large-tx")));
    }

    private static List<String> amountColumn(JdbcTemplate jdbc) {
        Map<String, Object> column = jdbc.queryForMap("SELECT COLUMN_TYPE, IS_NULLABLE, COLUMN_COMMENT FROM "
                                                      + "INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = ? AND "
                                                      + "TABLE_NAME = 'RESERVATION' AND COLUMN_NAME = 'AMOUNT'",
                                                      DECIMAL_DATABASE);
        return Stream.of("COLUMN_TYPE", "IS_NULLABLE", "COLUMN_COMMENT").map(key -> String.valueOf(column.get(key))).toList();
    }

    private static BigDecimal amount(JdbcTemplate jdbc, String transactionId) {
        return jdbc.queryForObject("SELECT AMOUNT FROM RESERVATION WHERE TRANSACTION_ID = ?", BigDecimal.class,
                                   transactionId);
    }

    private static List<String> migratedRow(JdbcTemplate jdbc) {
        Map<String, Object> row = jdbc.queryForMap("SELECT STATUS, ATTEMPTS, VERSION, CARD_ID, "
                                                   + "CREATED_AT IS NOT NULL AS CREATED, UPDATED_AT IS NOT NULL AS UPDATED "
                                                   + "FROM RESERVATION WHERE TRANSACTION_ID = 'old-flow-tx'");
        return Stream.of("STATUS", "ATTEMPTS", "VERSION", "CARD_ID", "CREATED", "UPDATED")
                     .map(column -> String.valueOf(row.get(column)))
                     .toList();
    }

    private static void migrate(DriverManagerDataSource dataSource, String target) {
        Flyway.configure()
              .dataSource(dataSource)
              .locations("classpath:db/migration")
              .target(target)
              .load()
              .migrate();
    }

    private static DriverManagerDataSource createDatabase(String database) throws SQLException {
        try (Connection connection = DriverManager.getConnection(url(""), "root", rootPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + database);
            statement.execute("CREATE DATABASE " + database);
        }
        return new DriverManagerDataSource(url(database), "root", rootPassword());
    }

    private static String url(String database) {
        return "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(3306) + "/" + database
               + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true";
    }

    private static String rootPassword() {
        return MYSQL.getEnvMap().get("MYSQL_ROOT_PASSWORD");
    }
}
