package hu.otp.ticket.service.ticket.api.it;

import static hu.otp.ticket.service.Const.BUDAPEST_ZONE_ID;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDateTime;
import java.time.ZonedDateTime;

import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.model.ReservationLock;
import hu.otp.ticket.service.ticket.api.persistentlayer.ReservationLockRepository;
import hu.otp.ticket.service.ticket.api.persistentlayer.ReservationRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class TicketPersistenceIT extends IntegrationTestSupport {

    private static final Long EVENT_ID = 1L;

    private static final Long USER_ID = 1000L;

    private static final ZonedDateTime LOCKED_AT = ZonedDateTime.of(LocalDateTime.of(2026, 11, 26, 12, 30), BUDAPEST_ZONE_ID);

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private ReservationLockRepository lockRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void shouldKeepReservationValuesWhenReservationIsSavedAndReloaded() {
        Reservation reservation = Reservation.builder()
                                             .eventId(EVENT_ID)
                                             .seatCode("S2")
                                             .userId(USER_ID)
                                             .transactionId("it-reservation-0001")
                                             .status("NEW")
                                             .build();

        Long reservationId = reservationRepository.saveAndFlush(reservation).getId();
        entityManager.clear();

        Reservation reloaded = reservationRepository.findById(reservationId).orElseThrow();
        assertEquals(EVENT_ID, reloaded.getEventId());
        assertEquals("S2", reloaded.getSeatCode());
        assertEquals(USER_ID, reloaded.getUserId());
        assertEquals("it-reservation-0001", reloaded.getTransactionId());
        assertEquals("NEW", reloaded.getStatus());
    }

    @Test
    void shouldFindLockWithCreationTimeWhenLockIsSaved() {
        ReservationLock lock = ReservationLock.builder()
                                              .eventId(EVENT_ID)
                                              .userId(USER_ID)
                                              .transactionId("it-lock-0001")
                                              .createdAt(LOCKED_AT)
                                              .build();

        lockRepository.saveAndFlush(lock);
        entityManager.clear();

        ReservationLock reloaded = lockRepository.findByUserIdAndEventId(USER_ID, EVENT_ID).orElseThrow();
        assertEquals("it-lock-0001", reloaded.getTransactionId());
        assertEquals(LOCKED_AT.toInstant(), reloaded.getCreatedAt().toInstant());
    }
}
