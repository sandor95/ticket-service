package hu.otp.ticket.service.core.api.payment.model;

import java.math.BigDecimal;

import hu.otp.ticket.service.model.Currency;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

@Builder
public record PaymentRequestDTO(Long userId, String cardId,
                                @Schema(description = "Positive amount; at most 13 integer digits and the currency's "
                                                      + "fraction digits (HUF: 2)",
                                        minimum = "0", exclusiveMinimum = true, maximum = "9999999999999.99")
                                BigDecimal amount,
                                @Schema(implementation = String.class) Currency currency,
                                String paymentTransactionId) {
}
