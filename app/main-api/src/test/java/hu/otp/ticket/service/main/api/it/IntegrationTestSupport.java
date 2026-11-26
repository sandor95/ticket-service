package hu.otp.ticket.service.main.api.it;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.TimeZone;

import hu.otp.ticket.service.main.api.MainApiApplication;
import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

@Tag("testcontainers")
@SpringBootTest(classes = MainApiApplication.class, properties = "spring.config.import=file:src/main/resources/application.yml")
abstract class IntegrationTestSupport {

    private static final Path RABBIT_DEFINITIONS = Path.of("../../tools/rabbit_mq/definitions.json");

    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3.12.10-management-alpine");

    static {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Budapest"));
        RABBIT.start();
        importRabbitDefinitions();
    }

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        registry.add("spring.rabbitmq.host", RABBIT::getHost);
        registry.add("spring.rabbitmq.port", RABBIT::getAmqpPort);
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
