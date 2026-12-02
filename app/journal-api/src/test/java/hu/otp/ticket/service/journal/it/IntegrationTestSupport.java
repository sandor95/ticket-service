package hu.otp.ticket.service.journal.it;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.TimeZone;

import hu.otp.ticket.service.journal.JournalConsumerApplication;
import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

@Tag("testcontainers")
@SpringBootTest(classes = JournalConsumerApplication.class,
        properties = "spring.config.import=file:src/main/resources/application.yml")
abstract class IntegrationTestSupport {

    private static final Path DATABASE_SCRIPTS = Path.of("../../tools/database");

    // Same order as docker-entrypoint-initdb.d in tools/docker-compose.yml
    private static final List<String> SCHEMA_SCRIPTS =
            List.of("init.sql", "partner_db.sql", "core_db.sql", "ticket_db.sql", "journal_db.sql");

    private static final Path RABBIT_DEFINITIONS = Path.of("../../tools/rabbit_mq/definitions.json");

    static final MySQLContainer MYSQL = new MySQLContainer("mysql:9.7.4-oracle")
            .withDatabaseName("DB_ADMIN")
            .withUsername("DB_ADMIN")
            .withPassword("DB_ADMIN_123")
            .withEnv("TZ", "Europe/Budapest");

    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4.4.1-management-alpine");

    static {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Budapest"));
        MYSQL.start();
        initializeSchemas();
        RABBIT.start();
        importRabbitDefinitions();
    }

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                     () -> "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(3306) + "/JOURNAL_DEV"
                             + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true");
        registry.add("spring.datasource.username", () -> "JOURNAL");
        registry.add("spring.datasource.password", () -> "JOURNAL_123");
        registry.add("spring.rabbitmq.host", RABBIT::getHost);
        registry.add("spring.rabbitmq.port", RABBIT::getAmqpPort);
    }

    private static void initializeSchemas() {
        for (String script : SCHEMA_SCRIPTS) {
            copy(MYSQL, DATABASE_SCRIPTS.resolve(script), "/etc/db_scripts/" + script);
            run(MYSQL, "sh", "-c", "mysql -uroot -p\"$MYSQL_ROOT_PASSWORD\" < /etc/db_scripts/" + script);
        }
    }

    private static void importRabbitDefinitions() {
        copy(RABBIT, RABBIT_DEFINITIONS, "/tmp/definitions.json");
        run(RABBIT, "rabbitmqctl", "import_definitions", "/tmp/definitions.json");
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
