package hu.otp.partner.persistentlayer;

import java.util.List;
import java.util.Optional;

import hu.otp.partner.common.model.Ticket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface TicketRepository extends JpaRepository<Ticket, Long> {

    @Query("""
            select t from Ticket t
            join t.event e
            join fetch t.seat s
            where e.id = :eventId
            and s.seatCode = :seatCode
        """)
    Optional<Ticket> findByEventIdAndSeatId(Long eventId, String seatCode);

    boolean existsByReservationId(Long reservationId);

    // NOTE: the seat id is read first without a lock, so the locking read hits UQ_TICKET_EVENT_SEAT and locks one row only
    default Optional<Ticket> lockByEventIdAndSeatCode(Long eventId, String seatCode) {
        return findSeatIdByCode(seatCode).flatMap(seatId -> lockByEventIdAndSeatId(eventId, seatId));
    }

    @Query(value = "SELECT CAST(MIN(S.ID) AS SIGNED) FROM SEAT S WHERE S.SEAT_CODE = :seatCode", nativeQuery = true)
    Optional<Long> findSeatIdByCode(@Param("seatCode") String seatCode);

    @Query(value = "SELECT T.* FROM TICKET T WHERE T.EVENT_ID = :eventId AND T.SEAT_ID = :seatId FOR UPDATE",
           nativeQuery = true)
    Optional<Ticket> lockByEventIdAndSeatId(@Param("eventId") Long eventId, @Param("seatId") Long seatId);

    @Query(value = """
            SELECT CAST(T.ID AS SIGNED) FROM TICKET T
            WHERE T.SOLD_TX_ID IS NULL AND T.HOLD_TX_ID IS NOT NULL AND T.HOLD_EXPIRES_AT <= NOW()
            ORDER BY T.HOLD_EXPIRES_AT
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<Long> lockExpiredHolds(@Param("batchSize") int batchSize);
}