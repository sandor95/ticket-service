package hu.otp.ticket.service.core.api.payment;

import hu.otp.ticket.service.core.api.payment.exception.PaymentException;

public interface PaymentLockService {

    String lock(String transactionId, String cardId, Long userId) throws PaymentException;

    void unlock(String transactionId, String owner);

    boolean isActive(String transactionId);
}
