package hu.otp.ticket.service.core.api.payment;

import hu.otp.ticket.service.core.api.model.Payment;
import hu.otp.ticket.service.core.api.model.PaymentStatus;
import hu.otp.ticket.service.core.api.payment.model.PaymentResponseDTO;
import org.springframework.stereotype.Component;

@Component
public class PaymentConverter {

    public PaymentResponseDTO convertToDTO(Payment payment) {
        return PaymentResponseDTO.builder()
                                .paymentTransactionId(payment.getPaymentTransactionId())
                                .success(payment.getStatus() == PaymentStatus.PAID)
                                .errorCode(payment.getErrorCode())
                                .build();
    }
}
