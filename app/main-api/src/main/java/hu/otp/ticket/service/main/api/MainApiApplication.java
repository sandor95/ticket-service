package hu.otp.ticket.service.main.api;

import hu.otp.trace.TraceAmqpConfiguration;
import hu.otp.trace.TraceWebConfiguration;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Contact;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;

@OpenAPIDefinition(info = @Info(title = "OTP Mobil - Ticket Service MAIN-API definition",
        description = "Ticket Service public api module.",
        contact = @Contact(name = "OTP Mobil Kft.", email = "info@otpmobil.com"), version = "v1"))
@EnableRabbit
@ComponentScan("hu.otp.ticket.service.*")
@Import({TraceWebConfiguration.class, TraceAmqpConfiguration.class})
@SpringBootApplication
public class MainApiApplication {

    public static final String APP_NAME = "MAIN-API";

    public static void main(String[] args) {
        SpringApplication.run(MainApiApplication.class, args);
    }
}