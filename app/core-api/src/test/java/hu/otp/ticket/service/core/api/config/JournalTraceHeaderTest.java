package hu.otp.ticket.service.core.api.config;

import static hu.otp.ticket.service.Const.BUDAPEST_ZONE_ID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.time.ZonedDateTime;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalType;
import hu.otp.trace.TraceAmqpConfiguration;
import hu.otp.trace.TraceIds;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.connection.Connection;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

// NOTE: a real RabbitTemplate, customized as Spring Boot does it, over a mocked channel
@ExtendWith(MockitoExtension.class)
class JournalTraceHeaderTest {

    @Mock
    private ConnectionFactory connectionFactory;

    @Mock
    private Connection connection;

    @Mock
    private Channel channel;

    @Captor
    private ArgumentCaptor<AMQP.BasicProperties> propertiesCaptor;

    @Test
    void shouldSendJournalWithTraceIdOfCurrentRequest() throws Exception {
        when(connectionFactory.createConnection()).thenReturn(connection);
        when(connection.createChannel(false)).thenReturn(channel);
        RabbitTemplate rabbitTemplate = new RabbitTemplate(connectionFactory);
        new TraceAmqpConfiguration().traceIdRabbitTemplateCustomizer().customize(rabbitTemplate);
        JournalService journalService = new JournalConfiguration().journalService("JOURNAL", "CENTRAL", rabbitTemplate);
        Journal journal = Journal.builder()
                                 .user("1000")
                                 .application("CORE-API")
                                 .timestamp(ZonedDateTime.of(LocalDateTime.of(2026, 11, 26, 12, 0), BUDAPEST_ZONE_ID))
                                 .type(JournalType.PAYMENT)
                                 .content("Successful payment transaction!")
                                 .build();

        try (TraceIds.Scope scope = TraceIds.open("payment-trace-id")) {
            journalService.save(journal);
        }

        verify(channel).basicPublish(eq("JOURNAL"), eq("CENTRAL"), anyBoolean(), propertiesCaptor.capture(), any());
        assertEquals("payment-trace-id", String.valueOf(propertiesCaptor.getValue().getHeaders().get(TraceIds.HEADER)));
    }
}
