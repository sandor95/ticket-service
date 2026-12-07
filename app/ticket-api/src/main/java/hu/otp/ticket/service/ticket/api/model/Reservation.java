package hu.otp.ticket.service.ticket.api.model;

import java.math.BigDecimal;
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
import lombok.Setter;

@Getter
@Setter
@Builder(toBuilder = true)
@Entity
@Table(name = "RESERVATION")
@NoArgsConstructor
@AllArgsConstructor
public class Reservation extends DatabaseEntry {

    @Column(name = "EVENT_ID", nullable = false)
    private Long eventId;

    @Column(name = "SEAT_CODE", nullable = false)
    private String seatCode;

    @Column(name = "USER_ID", nullable = false)
    private Long userId;

    @Column(name = "CARD_ID")
    private String cardId;

    @Column(name = "AMOUNT")
    private BigDecimal amount;

    @Column(name = "CURRENCY")
    private String currency;

    @Column(name = "EVENT_NAME")
    private String eventName;

    @Column(name = "EVENT_START")
    private Instant eventStart;

    @Column(name = "EVENT_END")
    private Instant eventEnd;

    @Column(name = "TRANSACTION_ID", nullable = false, unique = true)
    private String transactionId;

    // NOTE: status, hold expiry, partner reservation id, attempts and version change only through conditional
    // updates; updatable = false keeps a dirty managed entity from overwriting another writer's change
    @Enumerated(EnumType.STRING)
    @Column(name = "STATUS", nullable = false, updatable = false)
    private ReservationStatus status;

    @Column(name = "HOLD_EXPIRES_AT", updatable = false)
    private Instant holdExpiresAt;

    @Column(name = "PARTNER_RESERVATION_ID", updatable = false)
    private Long partnerReservationId;

    @Builder.Default
    @Column(name = "ATTEMPTS", nullable = false, updatable = false)
    private int attempts = 0;

    @Builder.Default
    @Column(name = "VERSION", nullable = false, updatable = false)
    private long version = 0;

    // NOTE: both times come from the database clock (column defaults and conditional updates)
    @Column(name = "CREATED_AT", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "UPDATED_AT", insertable = false, updatable = false)
    private Instant updatedAt;
}
