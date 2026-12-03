package hu.otp.ticket.service.core.api.payment;

import hu.otp.ticket.service.core.api.model.Payment;
import hu.otp.ticket.service.core.api.payment.exception.PaymentException;
import hu.otp.ticket.service.core.api.payment.model.PaymentRequestDTO;

public interface PaymentService {

    Payment pay(PaymentRequestDTO request) throws PaymentException;
}
