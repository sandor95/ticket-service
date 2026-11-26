package hu.otp.ticket.service.ticket.api.config;

import hu.otp.ticket.service.journal.ExternalJournalService;
import hu.otp.ticket.service.journal.JournalService;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class JournalConfiguration {

    @Bean
    public JournalService journalService(@Value("${spring.rabbitmq.stream.routing-key}") String routingKey,
                                         @Value("${spring.rabbitmq.stream.topic-key}") String topicKey,
                                         RabbitTemplate rabbitTemplate) {
        ObjectMapper objectMapper = JsonMapper.builder()
                                            .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
                                            .disable(DateTimeFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
                                            .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                                            .build();
        return new ExternalJournalService(objectMapper, rabbitTemplate, routingKey, topicKey);
    }
}