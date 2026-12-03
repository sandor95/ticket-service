package hu.otp.ticket.service.ticket.api.persistentlayer;

import java.util.List;
import java.util.Optional;

import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.model.ReservationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    Optional<Reservation> findByEventIdAndSeatCode(Long eventId, String seatCode);

    // NOTE: the row moves only from the status and version the caller read; the database clock sets UPDATED_AT
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
           update Reservation r
              set r.status = :target,
                  r.holdExpiresAt = :#{#reservation.holdExpiresAt},
                  r.partnerReservationId = :#{#reservation.partnerReservationId},
                  r.version = r.version + 1,
                  r.updatedAt = current_timestamp
            where r.id = :#{#reservation.id}
              and r.status = :#{#reservation.status}
              and r.version = :#{#reservation.version}
           """)
    int moveFromReadVersion(@Param("reservation") Reservation reservation, @Param("target") ReservationStatus target);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
           delete from Reservation r
            where r.id = :#{#reservation.id}
              and r.status = :#{#reservation.status}
              and r.version = :#{#reservation.version}
           """)
    int deleteAtReadVersion(@Param("reservation") Reservation reservation);

    // NOTE: plan section 5: non-terminal rows untouched for the minimum age, oldest first, by the database clock
    @Query(value = """
                   SELECT * FROM RESERVATION
                    WHERE STATUS IN ('PENDING', 'HELD', 'PAID', 'CANCELLING', 'REFUND_PENDING')
                      AND UPDATED_AT < NOW(3) - INTERVAL :minAgeMillis * 1000 MICROSECOND
                    ORDER BY UPDATED_AT, ID
                    LIMIT :batchSize
                   """, nativeQuery = true)
    List<Reservation> findDueForReconciliation(@Param("minAgeMillis") long minAgeMillis, @Param("batchSize") int batchSize);

    // NOTE: the reconciler claims the row from the version it read; a request that read the same version stops
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
           update Reservation r
              set r.attempts = r.attempts + 1,
                  r.version = r.version + 1,
                  r.updatedAt = current_timestamp
            where r.id = :#{#reservation.id}
              and r.status = :#{#reservation.status}
              and r.version = :#{#reservation.version}
           """)
    int countAttemptAtReadVersion(@Param("reservation") Reservation reservation);
}
