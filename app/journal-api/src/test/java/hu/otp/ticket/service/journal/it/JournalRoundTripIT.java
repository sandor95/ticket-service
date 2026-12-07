package hu.otp.ticket.service.journal.it;

import static hu.otp.ticket.service.Const.BUDAPEST_ZONE_ID;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import hu.otp.ticket.service.journal.ExternalJournalService;
import hu.otp.ticket.service.journal.consumer.JournalServiceImpl;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalDbModel;
import hu.otp.ticket.service.journal.model.JournalType;
import hu.otp.ticket.service.journal.persistentlayer.JournalRepository;
import hu.otp.trace.TraceAmqpConfiguration;
import hu.otp.trace.TraceIds;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.ObjectMapper;

class JournalRoundTripIT extends IntegrationTestSupport {

    private static final Duration MAX_WAIT = Duration.ofSeconds(20);

    private static final ZonedDateTime SENT_AT = ZonedDateTime.of(LocalDateTime.of(2026, 11, 26, 12, 45), BUDAPEST_ZONE_ID);

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JournalRepository repository;

    @Test
    void shouldStoreJournalWhenProducerSendsItThroughTheBroker() throws InterruptedException {
        String content = "round trip " + System.nanoTime();
        Journal journal = Journal.builder()
                                 .user("2000")
                                 .application("CORE-API")
                                 .timestamp(SENT_AT)
                                 .type(JournalType.PAYMENT)
                                 .content(content)
                                 .build();
        ExternalJournalService producer = new ExternalJournalService(objectMapper, producerTemplate(), "JOURNAL", "CENTRAL");

        producer.save(journal);

        JournalDbModel stored = awaitJournal(content).orElseThrow();
        assertEquals("2000", stored.getUser());
        assertEquals("CORE-API", stored.getApplication());
        assertEquals(JournalType.PAYMENT, stored.getType());
        assertEquals(SENT_AT.toInstant(), stored.getTimestamp().toInstant());
    }

    @Test
    void shouldLogStoredJournalWithTraceIdOfProducer() throws InterruptedException {
        String content = "traced " + System.nanoTime();
        Logger logger = (Logger) LoggerFactory.getLogger(JournalServiceImpl.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            try (TraceIds.Scope scope = TraceIds.open("journal-round-trip-id")) {
                tracingProducer().save(seatReservation(content));
            }
            awaitJournal(content).orElseThrow();
        } finally {
            logger.detachAppender(appender);
        }

        assertEquals(List.of("journal-round-trip-id"), storedIds(appender));
    }

    private static Journal seatReservation(String content) {
        return Journal.builder()
                      .user("2000")
                      .application("TICKET-API")
                      .timestamp(SENT_AT)
                      .type(JournalType.SEAT_RESERVATION)
                      .content(content)
                      .build();
    }

    private ExternalJournalService tracingProducer() {
        RabbitTemplate template = producerTemplate();
        new TraceAmqpConfiguration().traceIdRabbitTemplateCustomizer().customize(template);
        return new ExternalJournalService(objectMapper, template, "JOURNAL", "CENTRAL");
    }

    private static List<String> storedIds(ListAppender<ILoggingEvent> appender) {
        String stored = "Journal entry stored, type: SEAT_RESERVATION";
        return appender.list.stream()
                            .filter(event -> stored.equals(event.getFormattedMessage()))
                            .map(event -> event.getMDCPropertyMap().get(TraceIds.MDC_KEY))
                            .toList();
    }

    private static RabbitTemplate producerTemplate() {
        CachingConnectionFactory connectionFactory = new CachingConnectionFactory(RABBIT.getHost(), RABBIT.getAmqpPort());
        connectionFactory.setUsername("api_service");
        connectionFactory.setPassword("api_service_123");
        return new RabbitTemplate(connectionFactory);
    }

    private Optional<JournalDbModel> awaitJournal(String content) throws InterruptedException {
        Instant deadline = Instant.now().plus(MAX_WAIT);
        Optional<JournalDbModel> stored = findByContent(content);
        while (stored.isEmpty() && Instant.now().isBefore(deadline)) {
            Thread.sleep(200);
            stored = findByContent(content);
        }
        return stored;
    }

    private Optional<JournalDbModel> findByContent(String content) {
        return repository.findAll().stream().filter(journal -> content.equals(journal.getContent())).findFirst();
    }
}
