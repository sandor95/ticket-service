package hu.otp.ticket.service.ticket.api.reservation;

import java.time.Duration;

import hu.otp.ticket.service.ticket.api.model.ReservationLock;
import hu.otp.ticket.service.ticket.api.persistentlayer.ReservationLockRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@RequiredArgsConstructor
@Service
public class ReservationLockServiceImpl implements ReservationLockService {

    private final ReservationLockRepository lockRepository;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.SERIALIZABLE)
    public ReservationLock lock(Long eventId, Long userId, String transactionId) {
        ReservationLock lock = createLock(eventId, userId, transactionId);
        log.debug("Locking for user id: {}, eventId: {}", userId, eventId);
        return lockRepository.save(lock);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.SERIALIZABLE)
    public void unlock(ReservationLock lock) {
        // NOTE: a request releases only its own lock; a lock taken over after the stale-lock cleanup stays
        int released = lockRepository.deleteOwnedBy(lock.getTransactionId());
        log.debug("Unlocking for user id: {}, eventId: {}, released: {}", lock.getUserId(), lock.getEventId(), released);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public int releaseStaleLocks(Duration minAge) {
        int released = lockRepository.deleteOlderThan(minAge.toSeconds());
        if (released > 0) {
            log.warn("Released {} reservation locks older than {}", released, minAge);
        }
        return released;
    }

    private ReservationLock createLock(Long eventId, Long userId, String transactionId) {
        return ReservationLock.builder()
                            .eventId(eventId)
                            .userId(userId)
                            .transactionId(transactionId)
                            .build();
    }
}