package hu.otp.ticket.service.ticket.api.it;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.UUID;

import hu.otp.ticket.service.ticket.api.model.ReservationLock;
import hu.otp.ticket.service.ticket.api.persistentlayer.UniqueKeys;
import hu.otp.ticket.service.ticket.api.reservation.ReservationLockService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

class ReservationLockIT extends IntegrationTestSupport {

    private static final Duration RECONCILER_MIN_AGE = Duration.ofMinutes(3);

    @Autowired
    private ReservationLockService lockService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void shouldReleaseTheLockOnlyForItsOwner() {
        // given
        ReservationLock owned = lockService.lock(5101L, 2001L, tx());
        ReservationLock foreign = ReservationLock.builder().eventId(5101L).userId(2001L).transactionId(tx()).build();

        // when
        lockService.unlock(foreign);

        // then
        assertTrue(lockExists(owned.getTransactionId()), "another transaction cannot release the lock");
        lockService.unlock(owned);
        assertFalse(lockExists(owned.getTransactionId()));
    }

    @Test
    void shouldRefuseSecondLockOfTheSameUserAndEvent() {
        // given
        lockService.lock(5102L, 2002L, tx());

        // when
        DataIntegrityViolationException refused = assertThrows(DataIntegrityViolationException.class,
                                                               () -> lockService.lock(5102L, 2002L, tx()));

        // then
        assertTrue(UniqueKeys.isViolated(refused, UniqueKeys.EVENT_USER), "T-18: the lock key is named in the violation");
    }

    @Test
    void shouldReleaseOnlyLocksOlderThanTheReconcilerMinimumAge() {
        // given
        String stale = lockService.lock(5103L, 2003L, tx()).getTransactionId();
        String fresh = lockService.lock(5104L, 2003L, tx()).getTransactionId();
        String almostStale = lockService.lock(5105L, 2003L, tx()).getTransactionId();
        backdate(stale, "INTERVAL 181 SECOND");
        backdate(almostStale, "INTERVAL 170 SECOND");

        // when
        int released = lockService.releaseStaleLocks(RECONCILER_MIN_AGE);

        // then
        assertTrue(released >= 1);
        assertFalse(lockExists(stale));
        assertTrue(lockExists(fresh));
        assertTrue(lockExists(almostStale));
    }

    @Test
    void shouldLetTheUserLockAgainAfterTheStaleLockWasReleased() {
        // given
        String crashed = lockService.lock(5106L, 2004L, tx()).getTransactionId();
        backdate(crashed, "INTERVAL 4 MINUTE");
        lockService.releaseStaleLocks(RECONCILER_MIN_AGE);

        // when
        ReservationLock next = lockService.lock(5106L, 2004L, tx());

        // then
        assertTrue(lockExists(next.getTransactionId()));
        lockService.unlock(ReservationLock.builder().transactionId(crashed).build());
        assertTrue(lockExists(next.getTransactionId()), "the crashed request's late unlock leaves the new owner's lock");
    }

    private void backdate(String transactionId, String interval) {
        jdbcTemplate.update("UPDATE RESERVATION_LOCK SET CREATED_AT = NOW() - " + interval + " WHERE TRANSACTION_ID = ?",
                            transactionId);
    }

    private boolean lockExists(String transactionId) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM RESERVATION_LOCK WHERE TRANSACTION_ID = ?", Integer.class,
                                           transactionId) == 1;
    }

    private static String tx() {
        return UUID.randomUUID().toString();
    }
}
