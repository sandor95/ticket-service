package hu.otp.ticket.service.journal.it;

import static hu.otp.ticket.service.Const.BUDAPEST_ZONE_ID;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDateTime;
import java.time.ZonedDateTime;

import hu.otp.ticket.service.journal.model.JournalDbModel;
import hu.otp.ticket.service.journal.model.JournalType;
import hu.otp.ticket.service.journal.persistentlayer.JournalRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class JournalPersistenceIT extends IntegrationTestSupport {

    private static final ZonedDateTime LOGGED_AT = ZonedDateTime.of(LocalDateTime.of(2026, 11, 26, 12, 30), BUDAPEST_ZONE_ID);

    @Autowired
    private JournalRepository repository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void shouldKeepLongContentAndTimestampWhenJournalIsSavedAndReloaded() {
        String longContent = "Seat reservation details ".repeat(4000);
        JournalDbModel journal = JournalDbModel.builder()
                                               .user("1000")
                                               .application("TICKET-API")
                                               .timestamp(LOGGED_AT)
                                               .type(JournalType.SEAT_RESERVATION)
                                               .content(longContent)
                                               .build();

        Long journalId = repository.saveAndFlush(journal).getId();
        entityManager.clear();

        JournalDbModel reloaded = repository.findById(journalId).orElseThrow();
        assertEquals("1000", reloaded.getUser());
        assertEquals("TICKET-API", reloaded.getApplication());
        assertEquals(LOGGED_AT.toInstant(), reloaded.getTimestamp().toInstant());
        assertEquals(JournalType.SEAT_RESERVATION, reloaded.getType());
        assertEquals(longContent, reloaded.getContent());
    }
}
