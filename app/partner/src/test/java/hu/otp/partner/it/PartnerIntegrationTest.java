package hu.otp.partner.it;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.TimeZone;

import hu.otp.partner.PartnerApplication;
import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mysql.MySQLContainer;

@Tag("testcontainers")
@SpringBootTest(classes = PartnerApplication.class,
                properties = {"spring.config.import=file:src/main/resources/application.yml", "spring.autoconfigure.exclude=",
                              "partner.expiry-job.initial-delay=PT1H", "partner.expiry-job.lock-at-least-for=PT0S",
                              "partner.api-keys.TICKET-API=test-partner-key", "partner.api-keys.OTHER-RESELLER=other-test-key"})
abstract class PartnerIntegrationTest {

    // NOTE: databases, users and grants only; the application context migrates its schema with Flyway
    private static final Path DATABASE_INIT = Path.of("../../tools/database/init.sql");

    static final MySQLContainer MYSQL = new MySQLContainer("mysql:9.7.4-oracle")
            .withDatabaseName("DB_ADMIN")
            .withUsername("DB_ADMIN")
            .withPassword("DB_ADMIN_123")
            .withEnv("TZ", "Europe/Budapest");

    static {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Budapest"));
        MYSQL.start();
        initializeDatabases();
    }

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> jdbcUrl("PARTNER"));
        registry.add("spring.datasource.username", () -> "PARTNER");
        registry.add("spring.datasource.password", () -> "PARTNER_123");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration,classpath:db/seed");
    }

    static String jdbcUrl(String database) {
        return "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(3306) + "/" + database
               + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true";
    }

    private static void initializeDatabases() {
        copy(MYSQL, DATABASE_INIT, "/etc/db_scripts/init.sql");
        run(MYSQL, "sh", "-c", "mysql -uroot -p\"$MYSQL_ROOT_PASSWORD\" < /etc/db_scripts/init.sql");
    }

    private static void copy(GenericContainer<?> container, Path hostFile, String containerPath) {
        String encodedContent;
        try {
            encodedContent = Base64.getEncoder().encodeToString(Files.readAllBytes(hostFile));
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot read " + hostFile, ex);
        }
        run(container, "sh", "-c", "mkdir -p \"$(dirname " + containerPath + ")\" && echo " + encodedContent
                                   + " | base64 -d > " + containerPath);
    }

    private static void run(GenericContainer<?> container, String... command) {
        try {
            Container.ExecResult result = container.execInContainer(command);
            if (result.getExitCode() != 0) {
                throw new IllegalStateException("Container command failed: " + String.join(" ", command)
                                                + System.lineSeparator() + result.getStderr());
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Container command failed: " + String.join(" ", command), ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Container command interrupted: " + String.join(" ", command), ex);
        }
    }
}
