package hu.otp.ticket.service.ticket.api.reservation.model;

import java.math.BigDecimal;
import java.time.ZonedDateTime;

import hu.otp.ticket.service.util.MoneyRules;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;

@Builder
@Getter
@Setter
@ToString
public class ReservationDTO {

    private Long userId;

    private String cardId;

    private Long eventId;

    private String eventName;

    private ZonedDateTime startTime;

    private ZonedDateTime endTime;

    private String seatCode;

    @ToString.Exclude
    private BigDecimal amount;

    // NOTE: the journal text embeds this string; a database-scale amount is written without trailing zeros
    @ToString.Include(name = "amount")
    private BigDecimal normalizedAmount() {
        return MoneyRules.normalize(amount);
    }

    private String currency;

    private String transactionId;

    private Long reservationId;

    @ToString.Exclude
    private String token;
}