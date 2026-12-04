package hu.otp.ticket.service.ticket.api.persistentlayer;

import java.util.Optional;

import hu.otp.ticket.service.ticket.api.model.ReservationLock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface ReservationLockRepository extends JpaRepository<ReservationLock, Long> {

    Optional<ReservationLock> findByUserIdAndEventId(Long userId, Long eventId);

    @Modifying
    @Query(value = "DELETE FROM RESERVATION_LOCK WHERE TRANSACTION_ID = :transactionId", nativeQuery = true)
    int deleteOwnedBy(@Param("transactionId") String transactionId);

    // NOTE: CREATED_AT and NOW() both come from the database clock, so an instance's clock skew does not matter
    @Modifying
    @Query(value = "DELETE FROM RESERVATION_LOCK WHERE CREATED_AT < NOW() - INTERVAL :seconds SECOND", nativeQuery = true)
    int deleteOlderThan(@Param("seconds") long seconds);
}
