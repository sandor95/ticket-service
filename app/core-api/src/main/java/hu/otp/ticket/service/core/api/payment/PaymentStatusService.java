package hu.otp.ticket.service.core.api.payment;

import hu.otp.ticket.service.core.api.payment.exception.PaymentStatusConflictException;
import hu.otp.ticket.service.core.api.payment.model.PaymentStatusDTO;

public interface PaymentStatusService {

    PaymentStatusDTO getStatus(String transactionId);

    PaymentStatusDTO voidPayment(String transactionId) throws PaymentStatusConflictException;

    PaymentStatusDTO refund(String transactionId) throws PaymentStatusConflictException;
}
