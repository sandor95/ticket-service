package hu.otp.ticket.service.ticket.api.reservation;

import java.time.Duration;

import hu.otp.ticket.service.ticket.api.model.ReservationLock;

public interface ReservationLockService {

    ReservationLock lock(Long eventId, Long userId, String transactionId);

    void unlock(ReservationLock lock);

    int releaseStaleLocks(Duration minAge);
}