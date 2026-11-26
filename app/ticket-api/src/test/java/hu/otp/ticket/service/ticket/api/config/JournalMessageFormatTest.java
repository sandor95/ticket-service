package hu.otp.ticket.service.ticket.api.config;

import static hu.otp.ticket.service.Const.BUDAPEST_ZONE_ID;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;

import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

@ExtendWith(MockitoExtension.class)
class JournalMessageFormatTest {

    private static final String ROUTING_KEY = "JOURNAL";

    private static final String TOPIC_KEY = "CENTRAL";

    @Mock
    private RabbitTemplate rabbitTemplate;

    @Captor
    private ArgumentCaptor<Object> messageCaptor;

    @Test
    void shouldSendJournalInTheAgreedJsonFormatWhenJournalIsSaved() throws Exception {
        JournalService journalService = new JournalConfiguration().journalService(ROUTING_KEY, TOPIC_KEY, rabbitTemplate);
        Journal journal = Journal.builder()
                                 .user("1000")
                                 .application("CORE-API")
                                 .timestamp(ZonedDateTime.of(LocalDateTime.of(2026, 11, 26, 12, 0), BUDAPEST_ZONE_ID))
                                 .type(JournalType.PAYMENT)
                                 .content("Successful payment transaction!")
                                 .build();
        String expectedMessage = readContract();

        journalService.save(journal);

        verify(rabbitTemplate).convertAndSend(eq(ROUTING_KEY), eq(TOPIC_KEY), messageCaptor.capture());
        JSONAssert.assertEquals(expectedMessage, (String) messageCaptor.getValue(), JSONCompareMode.NON_EXTENSIBLE);
    }

    private static String readContract() throws Exception {
        try (InputStream stream = JournalMessageFormatTest.class.getResourceAsStream("/contract/ticket/journal-message.json")) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
