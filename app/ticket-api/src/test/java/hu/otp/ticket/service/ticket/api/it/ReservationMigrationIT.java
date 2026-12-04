package hu.otp.ticket.service.ticket.api.it;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class ReservationMigrationIT extends IntegrationTestSupport {

    private static final String DATABASE = "TICKET_UPGRADE_IT";

    @Test
    void shouldKeepTheReservationsOfTheOldFlowAsConfirmedSales() throws SQLException {
        // given
        createDatabase();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url(DATABASE), "root", rootPassword());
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
