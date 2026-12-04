package hu.otp.ticket.service.journal.consumer;

import static hu.otp.ticket.service.Const.BUDAPEST_ZONE_ID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import hu.otp.ticket.service.journal.JournalConsumerApplication;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class QueueListenerContractTest {

    private static final ZonedDateTime SENT_AT = ZonedDateTime.of(LocalDateTime.of(2026, 11, 26, 12, 0), BUDAPEST_ZONE_ID);

    @Mock
    private JournalService journalService;

    @Captor
    private ArgumentCaptor<Journal> journalCaptor;

    @Test
    void shouldReadJournalWhenMessageHasTheAgreedJsonFormat() throws Exception {
        QueueListener listener = new QueueListener(new JournalConsumerApplication().objectMapper(), journalService);
        String message = readContract();

        listener.listenJournalQueue(message);

        verify(journalService).saveJournal(journalCaptor.capture());
        Journal journal = journalCaptor.getValue();
        assertEquals("1000", journal.getUser());
        assertEquals("CORE-API", journal.getApplication());
        assertEquals(SENT_AT.toInstant(), journal.getTimestamp().toInstant());
        assertEquals(ZoneOffset.ofHours(1), journal.getTimestamp().getZone());
        assertEquals(JournalType.PAYMENT, journal.getType());
        assertEquals("Successful payment transaction!", journal.getContent());
    }

    @Test
    void shouldReadTheReconciliationJournalType() throws Exception {
        QueueListener listener = new QueueListener(new JournalConsumerApplication().objectMapper(), journalService);
        String message = readContract().replace("\"PAYMENT\"", "\"RECONCILIATION\"");

        listener.listenJournalQueue(message);

        verify(journalService).saveJournal(journalCaptor.capture());
        assertEquals(JournalType.RECONCILIATION, journalCaptor.getValue().getType());
    }

    private static String readContract() throws Exception {
        try (InputStream stream = QueueListenerContractTest.class.getResourceAsStream("/contract/journal/journal-message.json")) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
