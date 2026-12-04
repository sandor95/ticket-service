package hu.otp.ticket.service.system;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;

import org.testcontainers.containers.Container;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.toxiproxy.ToxiproxyContainer;

// NOTE: started once per test JVM; the pods named B start only for the scenarios that need two pods
final class Landscape {

    static final String PARTNER_KEY = "system-partner-key";

    static final String OTHER_RESELLER_KEY = "system-other-key";

    static final Network NETWORK = Network.newNetwork();

    static final MySQLContainer MYSQL = new MySQLContainer("mysql:9.7.4-oracle")
            .withDatabaseName("DB_ADMIN")
            .withUsername("DB_ADMIN")
            .withPassword("DB_ADMIN_123")
            .withEnv("TZ", "Europe/Budapest")
            .withNetwork(NETWORK)
            .withNetworkAliases("mysql");

    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4.4.1-management-alpine")
            .withNetwork(NETWORK)
            .withNetworkAliases("rabbit");

    static final ToxiproxyContainer TOXIPROXY = new ToxiproxyContainer("ghcr.io/shopify/toxiproxy:2.12.0")
            .withNetwork(NETWORK)
            .withNetworkAliases("toxiproxy");

    static final FaultProxy CORE_FAULTS = new FaultProxy("wiremock-core", NETWORK);

    static final FaultProxy PARTNER_FAULTS = new FaultProxy("wiremock-partner", NETWORK);

    static final ServiceContainer CORE_A = core("core-a");

    static final ServiceContainer CORE_B = core("core-b");

    static final ServiceContainer PARTNER_A = partner("partner-a");

    static final ServiceContainer PARTNER_B = partner("partner-b");

    static final ServiceContainer TICKET_A = ticket("ticket-a");

    static final ServiceContainer TICKET_B = ticket("ticket-b");

    static final ServiceContainer JOURNAL = new ServiceContainer("journal-api", "journal", NETWORK)
            .withEnv(database("JOURNAL_DEV", "JOURNAL", "JOURNAL_123"))
            .withEnv("MQ_HOST", "rabbit");

    static final ServiceContainer MAIN = new ServiceContainer("main-api", "main", 8082, NETWORK)
            .withEnv("CORE_API_URL", "http://core-a:8081/")
            .withEnv("TICKET_API_URL", "http://ticket-a:8083/")
            .withEnv("SPRING_PROFILES_ACTIVE", "scenario")
            .withEnv("MQ_HOST", "rabbit");

    static final Outages OUTAGES;

    private static final Path DATABASE_INIT = Path.of("../../tools/database/init.sql");

    private static final Path RABBIT_DEFINITIONS = Path.of("../../tools/rabbit_mq/definitions.json");

    static {
        MYSQL.start();
        copy(MYSQL, DATABASE_INIT, "/etc/db_scripts/init.sql");
        run(MYSQL, "sh", "-c", "mysql -uroot -p\"$MYSQL_ROOT_PASSWORD\" < /etc/db_scripts/init.sql");
        RABBIT.start();
        copy(RABBIT, RABBIT_DEFINITIONS, "/tmp/definitions.json");
        run(RABBIT, "rabbitmqctl", "import_definitions", "/tmp/definitions.json");
        TOXIPROXY.start();
        OUTAGES = new Outages(TOXIPROXY);
        CORE_FAULTS.start();
        PARTNER_FAULTS.start();
        CORE_A.start();
        PARTNER_A.start();
        JOURNAL.start();
        TICKET_A.start();
        MAIN.start();
        CORE_FAULTS.forwardTo(CORE_A);
        PARTNER_FAULTS.forwardTo(PARTNER_A);
    }

    private Landscape() {
    }

    // NOTE: a killed container sends no FIN, so MySQL would keep its sessions, and an open transaction with its row locks,
    // until its timeouts; dropping them is what the database does once it notices the dead peer
    static void kill(ServiceContainer pod) {
        String address = pod.ipAddress();
        pod.kill();
        String login = "mysql -uroot -p\"$MYSQL_ROOT_PASSWORD\" ";
        run(MYSQL, "sh", "-c", login + "-N -e \"SELECT ID FROM information_schema.PROCESSLIST WHERE HOST LIKE '" + address
                               + ":%'\" | while read id; do " + login + "-e \"KILL $id\" || true; done");
    }

    static String jdbcUrl(String database) {
        return "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(3306) + "/" + database
               + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true";
    }

    private static ServiceContainer core(String alias) {
        return new ServiceContainer("core-api", alias, 8081, NETWORK)
                .withEnv(database("CORE_DEV", "CORE", "CORE_123"))
                .withEnv("SPRING_PROFILES_ACTIVE", "local,scenario")
                .withEnv("MQ_HOST", "rabbit");
    }

    private static ServiceContainer partner(String alias) {
        return new ServiceContainer("partner", alias, 8084, NETWORK)
                .withEnv(database("PARTNER", "PARTNER", "PARTNER_123"))
                .withEnv("SPRING_PROFILES_ACTIVE", "local,scenario")
                .withEnv("PARTNER_API_KEY_TICKET_API", PARTNER_KEY)
                .withArguments(Map.of("partner.api-keys.OTHER-RESELLER", OTHER_RESELLER_KEY));
    }

    private static ServiceContainer ticket(String alias) {
        return new ServiceContainer("ticket-api", alias, 8083, NETWORK)
                .withEnv(database("TICKET_DEV", "TICKET", "TICKET_123"))
                .withEnv("MQ_HOST", "rabbit")
                .withEnv("CORE_API_URL", "http://toxiproxy:" + Outages.CORE_PORT + "/")
                .withEnv("PARTNER_API_URL", "http://toxiproxy:" + Outages.PARTNER_PORT + "/")
                .withEnv("PARTNER_API_KEY_TICKET_API", PARTNER_KEY)
                .withEnv("SPRING_PROFILES_ACTIVE", "scenario");
    }

    private static Map<String, String> database(String database, String user, String password) {
        return Map.of("DATABASE_CONNECTION_URL", "jdbc:mysql://mysql:3306/" + database
                                                 + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
                      "DATABASE_USERNAME", user,
                      "DATABASE_PASSWORD", password);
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
