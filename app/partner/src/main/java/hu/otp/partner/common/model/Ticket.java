package hu.otp.partner.common.model;

import java.math.BigDecimal;
import java.time.Instant;

import hu.otp.ticket.service.model.Currency;
import hu.otp.ticket.service.model.DatabaseEntry;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "TICKET")
public class Ticket extends DatabaseEntry {

    @Column(name = "PRICE")
    private BigDecimal price;

    @Column(name = "CURRENCY")
    @Enumerated(value = EnumType.STRING)
    private Currency currency;

    @Column(name = "RESERVATION_ID")
    private Long reservationId;

    @Column(name = "HOLD_CALLER")
    private String holdCaller;

    @Column(name = "HOLD_TX_ID")
    private String holdTxId;

    @Column(name = "HOLD_EXPIRES_AT", columnDefinition = "TIMESTAMP")
    private Instant holdExpiresAt;

    @Column(name = "SOLD_CALLER")
    private String soldCaller;

    @Column(name = "SOLD_TX_ID")
    private String soldTxId;

    @ManyToOne
    @JoinColumn(name = "EVENT_ID")
    private Event event;

    @ManyToOne
    @JoinColumn(name = "SEAT_ID")
    private Seat seat;

    public boolean isSold() {
        return soldTxId != null;
    }

    public boolean isHeld() {
        return soldTxId == null && holdTxId != null;
    }

    public boolean isSoldTo(String caller, String transactionId) {
        return isSold() && caller.equals(soldCaller) && transactionId.equals(soldTxId);
    }

    public boolean isHeldBy(String caller, String transactionId) {
        return isHeld() && caller.equals(holdCaller) && transactionId.equals(holdTxId);
    }

    public void clearHold() {
        holdCaller = null;
        holdTxId = null;
        holdExpiresAt = null;
    }
}
