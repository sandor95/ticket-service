package hu.otp.partner.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

// NOTE: T-29 (ADR-0012): the V3 expand migration on a V2 schema with integer prices
class PartnerMigrationIT extends PartnerIntegrationTest {

    private static final String DATABASE = "PARTNER_MIGRATION_IT";

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrateFromV2WithIntegerPrices() throws SQLException {
        createDatabase();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(jdbcUrl(DATABASE), "root", rootPassword());
        migrate(dataSource, "2");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO EVENT (ID, TITLE, LOCATION, START_TIME, END_TIME) "
                    + "VALUES (1, 'Migration Event', 'Budapest', '2030-01-01 18:00:00', '2030-01-01 22:00:00')");
        jdbc.update("INSERT INTO SEAT (ID, SEAT_CODE) VALUES (1, 'S1'), (2, 'S2')");
        jdbc.update("INSERT INTO TICKET (PRICE, CURRENCY, EVENT_ID, SEAT_ID) "
                    + "VALUES (4590, 'HUF', 1, 1), (2147483647, 'HUF', 1, 2)");
        migrate(dataSource, "latest");
    }

    @Test
    void shouldKeepEveryPriceWhenTheColumnBecomesDecimal() {
        assertEquals(0, new BigDecimal("4590").compareTo(price(1)));
        assertEquals(0, new BigDecimal("2147483647").compareTo(price(2)));
    }

    @Test
    void shouldKeepNullabilityAndAddCommentWhenTheColumnBecomesDecimal() {
        Map<String, Object> row = jdbc.queryForMap("SELECT COLUMN_TYPE, IS_NULLABLE, COLUMN_COMMENT FROM "
                                                   + "INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = ? AND TABLE_NAME = "
                                                   + "'TICKET' AND COLUMN_NAME = 'PRICE'", DATABASE);
        assertEquals(List.of("decimal(19,4)", "NO", "Price of the seat in CURRENCY"),
                     List.of(String.valueOf(row.get("COLUMN_TYPE")), String.valueOf(row.get("IS_NULLABLE")),
                             String.valueOf(row.get("COLUMN_COMMENT"))));
    }

    @Test
    void shouldRejectFractionalPriceWhileTheGateIsClosed() {
        DataAccessException failure = assertThrows(DataAccessException.class,
                () -> jdbc.update("UPDATE TICKET SET PRICE = 0.5 WHERE SEAT_ID = 1"));
        assertEquals(3819, ((SQLException) failure.getMostSpecificCause()).getErrorCode());
    }

    @Test
    void shouldRejectPriceAboveTheOldIntegerRangeWhileTheGateIsClosed() {
        assertThrows(DataAccessException.class, () -> jdbc.update("UPDATE TICKET SET PRICE = PRICE + 1 WHERE SEAT_ID = 2"));
    }

    private static BigDecimal price(int seatId) {
        return jdbc.queryForObject("SELECT PRICE FROM TICKET WHERE SEAT_ID = ?", BigDecimal.class, seatId);
    }

    private static void migrate(DriverManagerDataSource dataSource, String target) {
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").target(target).load().migrate();
    }

    private static void createDatabase() throws SQLException {
        try (Connection connection = DriverManager.getConnection(jdbcUrl(""), "root", rootPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + DATABASE);
            statement.execute("CREATE DATABASE " + DATABASE);
        }
    }

    private static String rootPassword() {
        return MYSQL.getEnvMap().get("MYSQL_ROOT_PASSWORD");
    }
}
