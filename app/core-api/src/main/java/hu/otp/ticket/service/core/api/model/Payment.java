package hu.otp.ticket.service.core.api.model;

import java.math.BigDecimal;
import java.time.ZonedDateTime;

import hu.otp.ticket.service.model.Currency;
import hu.otp.ticket.service.model.DatabaseEntry;
import jakarta.persistence.*;
import lombok.*;

@Builder(toBuilder = true)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "PAYMENT")
public class Payment extends DatabaseEntry {

    @Column(name = "USER_ID")
    private Long userId;

    @Column(name = "CARD_ID")
    private String cardId;

    @Column(name = "AMOUNT")
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "CURRENCY")
    private Currency currency;

    @Column(name = "PAYMENT_TRANSACTION_ID")
    private String paymentTransactionId;

    @Column(name = "TRANSACTION_TIME", columnDefinition = "TIMESTAMP")
    private ZonedDateTime transactionTime;

    @Column(name = "ERROR_CODE")
    private Integer errorCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "STATUS", nullable = false)
    private PaymentStatus status;

    @Column(name = "UPDATED_AT", columnDefinition = "TIMESTAMP")
    private ZonedDateTime updatedAt;
}
