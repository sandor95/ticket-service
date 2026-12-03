package hu.otp.ticket.service.core.api.payment.exception;

import hu.otp.ticket.service.core.api.payment.model.PaymentStatusDTO;
import lombok.Getter;

@Getter
public class PaymentStatusConflictException extends Exception {

    private final transient PaymentStatusDTO status;

    public PaymentStatusConflictException(PaymentStatusDTO status) {
        super("Payment " + status.paymentTransactionId() + " is " + status.status());
        this.status = status;
    }
}
