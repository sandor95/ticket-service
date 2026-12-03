package hu.otp.ticket.service.core.api.payment.model;

import hu.otp.ticket.service.core.api.model.PaymentStatus;
import lombok.Builder;

@Builder
public record PaymentStatusDTO(PaymentStatus status, Integer errorCode, String paymentTransactionId) {
}
