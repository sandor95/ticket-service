package hu.otp.ticket.service.core.api.payment;

import java.util.Optional;

import hu.otp.ticket.service.core.api.model.Payment;
import hu.otp.ticket.service.core.api.payment.exception.PaymentError;
import hu.otp.ticket.service.core.api.payment.exception.PaymentException;
import hu.otp.ticket.service.core.api.payment.model.PaymentRequestDTO;
import hu.otp.ticket.service.core.api.persistentlayer.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Slf4j
@RequiredArgsConstructor
@Service
public class PaymentServiceImpl implements PaymentService {

    private final PaymentRepository paymentRepository;

    private final PaymentLockService lockService;

    private final PaymentProcessor paymentProcessor;

    @Override
    public Payment pay(PaymentRequestDTO request) throws PaymentException {
        String transactionId = request.paymentTransactionId();
        Optional<Payment> stored = paymentRepository.findByPaymentTransactionId(transactionId);
        if (stored.isPresent()) {
            log.info("Payment {} replays its stored status {}", transactionId, stored.get().getStatus());
            return outcome(stored.get());
        }
        String lockOwner = lockService.lock(transactionId, request.cardId(), request.userId());
        Payment payment;
        try {
            payment = paymentProcessor.process(request);
        } catch (DataIntegrityViolationException ex) {
            // NOTE: a void or another request stored this transaction first; the debit rolled back
            payment = paymentRepository.findByPaymentTransactionId(transactionId).orElseThrow(() -> ex);
        } finally {
            lockService.unlock(transactionId, lockOwner);
        }
        return outcome(payment);
    }

    private Payment outcome(Payment payment) throws PaymentException {
        String transactionId = payment.getPaymentTransactionId();
        return switch (payment.getStatus()) {
            case PAID -> payment;
            case REJECTED -> throw new PaymentException(PaymentError.of(payment.getErrorCode()), transactionId);
            case VOIDED -> throw new PaymentException(PaymentError.PAYMENT_VOIDED, transactionId);
            case REFUNDED -> throw new PaymentException(PaymentError.PAYMENT_REFUNDED, transactionId);
            default -> throw new IllegalStateException("Unexpected stored payment status: " + payment.getStatus());
        };
    }
}
