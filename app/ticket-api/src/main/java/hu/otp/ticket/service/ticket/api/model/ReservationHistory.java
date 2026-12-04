package hu.otp.ticket.service.ticket.api.model;

import java.time.Instant;

import hu.otp.ticket.service.model.DatabaseEntry;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@Entity
@Table(name = "RESERVATION_HISTORY")
@NoArgsConstructor
@AllArgsConstructor
public class ReservationHistory extends DatabaseEntry {

    @Column(name = "TRANSACTION_ID", nullable = false)
    private String transactionId;

    @Column(name = "EVENT_ID", nullable = false)
    private Long eventId;

    @Column(name = "SEAT_CODE", nullable = false)
    private String seatCode;

    @Column(name = "USER_ID", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "FROM_STATUS")
    private ReservationStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "TO_STATUS", nullable = false)
    private ReservationStatus toStatus;

    @Column(name = "REASON", nullable = false)
    private String reason;

    @Column(name = "CREATED_AT", insertable = false, updatable = false)
    private Instant createdAt;
}
