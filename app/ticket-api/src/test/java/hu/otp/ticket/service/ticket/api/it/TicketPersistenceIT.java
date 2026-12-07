package hu.otp.ticket.service.ticket.api.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.model.ReservationLock;
import hu.otp.ticket.service.ticket.api.model.ReservationStatus;
import hu.otp.ticket.service.ticket.api.persistentlayer.ReservationLockRepository;
import hu.otp.ticket.service.ticket.api.persistentlayer.ReservationRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class TicketPersistenceIT extends IntegrationTestSupport {

    private static final Long EVENT_ID = 1L;

    private static final Long USER_ID = 1000L;

    private static final Instant EVENT_START = Instant.parse("2026-12-24T18:00:00Z");

    private static final Instant HOLD_EXPIRES_AT = Instant.parse("2026-12-03T10:30:00.123Z");

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private ReservationLockRepository lockRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void shouldKeepReservationValuesWhenReservationIsSavedAndReloaded() {
        Long reservationId = reservationRepository.saveAndFlush(heldReservation()).getId();
        entityManager.clear();

        Reservation reloaded = reservationRepository.findById(reservationId).orElseThrow();
        assertEquals(List.of(EVENT_ID, "S2", USER_ID, "C0001", new BigDecimal("1500.0000"), "HUF", "Concert",
                             "it-reservation-0001", 77L),
                     List.of(reloaded.getEventId(), reloaded.getSeatCode(), reloaded.getUserId(), reloaded.getCardId(),
                             reloaded.getAmount(), reloaded.getCurrency(), reloaded.getEventName(),
                             reloaded.getTransactionId(), reloaded.getPartnerReservationId()));
        assertEquals(List.of(EVENT_START, EVENT_START.plus(Duration.ofHours(2)), HOLD_EXPIRES_AT),
                     List.of(reloaded.getEventStart(), reloaded.getEventEnd(), reloaded.getHoldExpiresAt()));
        assertEquals(ReservationStatus.HELD, reloaded.getStatus());
        assertEquals(0, reloaded.getAttempts());
        assertEquals(0L, reloaded.getVersion());
        assertNotNull(reloaded.getCreatedAt());
        assertEquals(reloaded.getCreatedAt(), reloaded.getUpdatedAt());
    }

    private static Reservation heldReservation() {
        return Reservation.builder()
                          .eventId(EVENT_ID)
                          .seatCode("S2")
                          .userId(USER_ID)
                          .cardId("C0001")
                          .amount(new BigDecimal("1500"))
                          .currency("HUF")
                          .eventName("Concert")
                          .eventStart(EVENT_START)
                          .eventEnd(EVENT_START.plus(Duration.ofHours(2)))
                          .holdExpiresAt(HOLD_EXPIRES_AT)
                          .partnerReservationId(77L)
                          .transactionId("it-reservation-0001")
                          .status(ReservationStatus.HELD)
                          .build();
    }

    @Test
    void shouldTakeTheLockCreationTimeFromTheDatabaseClock() {
        ReservationLock lock = ReservationLock.builder()
                                              .eventId(EVENT_ID)
                                              .userId(USER_ID)
                                              .transactionId("it-lock-0001")
                                              .build();

        lockRepository.saveAndFlush(lock);
        entityManager.clear();

        ReservationLock reloaded = lockRepository.findByUserIdAndEventId(USER_ID, EVENT_ID).orElseThrow();
        Instant databaseNow = Instant.ofEpochSecond(jdbcTemplate.queryForObject("SELECT UNIX_TIMESTAMP()", Long.class));
        assertEquals("it-lock-0001", reloaded.getTransactionId());
        assertTrue(Duration.between(reloaded.getCreatedAt(), databaseNow).abs().toSeconds() <= 2,
                   "created " + reloaded.getCreatedAt() + ", database now " + databaseNow);
    }
}
