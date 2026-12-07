package hu.otp.partner.query.model;

import java.math.BigDecimal;

import hu.otp.ticket.service.model.Currency;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;


@Builder
public record SeatDTO(String id,
                      @Schema(description = "Positive price; at most 13 integer digits and the currency's "
                                            + "fraction digits (HUF: 2)",
                              minimum = "0", exclusiveMinimum = true, maximum = "9999999999999.99")
                      BigDecimal price,
                      @Schema(implementation = String.class)
                      Currency currency,
                      boolean reserved) {
}