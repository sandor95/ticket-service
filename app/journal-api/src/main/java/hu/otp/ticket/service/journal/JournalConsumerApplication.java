package hu.otp.ticket.service.journal;

import com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility;
import hu.otp.trace.TraceAmqpConfiguration;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

@EnableRabbit
@Import(TraceAmqpConfiguration.class)
@SpringBootApplication
public class JournalConsumerApplication {

    public static void main(String[] args) {
        SpringApplication.run(JournalConsumerApplication.class, args);
    }

    // Jackson 3 no longer detects non-public constructors; Journal is built through the package-private
    // constructor that Lombok @Builder generates, as with Jackson 2.
    @Bean
    public JsonMapper objectMapper() {
        return JsonMapper.builder()
                         .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
                         .disable(DateTimeFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
                         .changeDefaultVisibility(visibility -> visibility.withCreatorVisibility(Visibility.ANY))
                         .build();
    }
}