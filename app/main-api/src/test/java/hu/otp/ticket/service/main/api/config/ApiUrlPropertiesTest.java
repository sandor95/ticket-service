package hu.otp.ticket.service.main.api.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

class ApiUrlPropertiesTest {

    private static final String CORE_API_URL = "http://core-api:8081/";

    private static final String TICKET_API_URL = "http://ticket-api:8083/";

    @Test
    void shouldTakeEachApiUrlFromItsOwnEnvironmentVariableWhenBothAreSet() throws IOException {
        StandardEnvironment environment = environmentWith(Map.of("CORE_API_URL", CORE_API_URL,
                                                                 "TICKET_API_URL", TICKET_API_URL));

        assertEquals(CORE_API_URL, environment.getProperty("core-api.url"));
        assertEquals(TICKET_API_URL, environment.getProperty("ticket-api.url"));
    }

    @Test
    void shouldUseLocalDefaultsWhenNoEnvironmentVariableIsSet() throws IOException {
        StandardEnvironment environment = environmentWith(Map.of());

        assertEquals("http://localhost:8081/", environment.getProperty("core-api.url"));
        assertEquals("http://localhost:8083/", environment.getProperty("ticket-api.url"));
    }

    private static StandardEnvironment environmentWith(Map<String, Object> variables) throws IOException {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addFirst(new MapPropertySource("variables", variables));
        new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))
                                      .forEach(environment.getPropertySources()::addLast);
        return environment;
    }
}
