package hu.otp.ticket.service.core.api.payment;

import static hu.otp.ticket.service.core.api.CoreApiApplication.APP_NAME;
import static hu.otp.ticket.service.util.MoneyRules.normalize;

import java.util.Optional;

import hu.otp.ticket.service.core.api.model.Payment;
import hu.otp.ticket.service.core.api.model.PaymentStatus;
import hu.otp.ticket.service.core.api.payment.exception.PaymentError;
import hu.otp.ticket.service.core.api.payment.exception.PaymentStatusConflictException;
import hu.otp.ticket.service.core.api.payment.model.PaymentStatusDTO;
import hu.otp.ticket.service.core.api.persistentlayer.BankCardRepository;
import hu.otp.ticket.service.core.api.persistentlayer.PaymentLockRepository;
import hu.otp.ticket.service.core.api.persistentlayer.PaymentRepository;
import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalType;
import hu.otp.ticket.service.util.Util;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
public class PaymentStatusServiceImpl implements PaymentStatusService {

    private final PaymentRepository paymentRepository;

    private final PaymentLockRepository lockRepository;

    private final BankCardRepository bankCardRepository;

    private final PaymentLockService lockService;

    private final JournalService journalService;

    private final TransactionTemplate transaction;

    public PaymentStatusServiceImpl(PaymentRepository paymentRepository, PaymentLockRepository lockRepository,
                                    BankCardRepository bankCardRepository, PaymentLockService lockService,
                                    JournalService journalService, PlatformTransactionManager transactionManager) {
        this.paymentRepository = paymentRepository;
        this.lockRepository = lockRepository;
        this.bankCardRepository = bankCardRepository;
        this.lockService = lockService;
        this.journalService = journalService;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public PaymentStatusDTO getStatus(String transactionId) {
        return paymentRepository.findByPaymentTransactionId(transactionId)
                                .map(PaymentStatusServiceImpl::toDTO)
                                .orElseGet(() -> statusWithoutRow(transactionId));
    }

    private PaymentStatusDTO statusWithoutRow(String transactionId) {
        PaymentStatus status = lockService.isActive(transactionId) ? PaymentStatus.IN_PROGRESS : PaymentStatus.NOT_FOUND;
        return PaymentStatusDTO.builder().status(status).paymentTransactionId(transactionId).build();
    }

    @Override
    public PaymentStatusDTO voidPayment(String transactionId) throws PaymentStatusConflictException {
        Optional<Payment> stored = paymentRepository.findByPaymentTransactionId(transactionId);
        if (stored.isEmpty()) {
            if (lockService.isActive(transactionId)) {
                throw new PaymentStatusConflictException(PaymentStatusDTO.builder()
                                                                         .status(PaymentStatus.IN_PROGRESS)
                                                                         .errorCode(PaymentError.PAYMENT_IN_PROGRESS.errorCode)
                                                                         .paymentTransactionId(transactionId)
                                                                         .build());
            }
            storeVoided(transactionId);
            stored = paymentRepository.findByPaymentTransactionId(transactionId);
        }
        Payment payment = stored.orElseThrow();
        return switch (payment.getStatus()) {
            case REJECTED, VOIDED -> toDTO(payment);
            default -> throw new PaymentStatusConflictException(toDTO(payment));
        };
    }

    private void storeVoided(String transactionId) {
        try {
            transaction.executeWithoutResult(status -> {
                lockRepository.deleteExpired(transactionId);
                paymentRepository.insert(Payment.builder()
                                                .paymentTransactionId(transactionId)
                                                .status(PaymentStatus.VOIDED)
                                                .build());
            });
            log.info("Payment {} voided", transactionId);
            saveJournal("Payment voided: [" + transactionId + "]");
        } catch (DataIntegrityViolationException ex) {
            log.info("Payment {} was stored by another request before the void", transactionId);
        }
    }

    @Override
    public PaymentStatusDTO refund(String transactionId) throws PaymentStatusConflictException {
        Payment payment = transaction.execute(status -> refundIfPaid(transactionId));
        if (payment == null) {
            throw new PaymentStatusConflictException(PaymentStatusDTO.builder()
                                                                     .status(PaymentStatus.NOT_FOUND)
                                                                     .paymentTransactionId(transactionId)
                                                                     .build());
        }
        return switch (payment.getStatus()) {
            case PAID -> {
                journalRefund(transactionId, payment);
                yield refunded(payment);
            }
            case REFUNDED -> refunded(payment);
            default -> throw new PaymentStatusConflictException(toDTO(payment));
        };
    }

    private void journalRefund(String transactionId, Payment payment) {
        String amount = normalize(payment.getAmount()).toPlainString();
        log.info("Payment {} refunded: {} {} to card {}", transactionId, amount, payment.getCurrency(), payment.getCardId());
        saveJournal("Payment refunded: [" + transactionId + "], amount: " + amount + " "
                    + payment.getCurrency() + ", card: " + payment.getCardId());
    }

    private Payment refundIfPaid(String transactionId) {
        Optional<Payment> payment = paymentRepository.findForUpdate(transactionId);
        payment.filter(p -> p.getStatus() == PaymentStatus.PAID)
               .ifPresent(p -> {
                   bankCardRepository.credit(p.getCardId(), p.getAmount());
                   paymentRepository.markRefunded(transactionId);
               });
        return payment.orElse(null);
    }

    private static PaymentStatusDTO refunded(Payment payment) {
        return PaymentStatusDTO.builder()
                               .status(PaymentStatus.REFUNDED)
                               .paymentTransactionId(payment.getPaymentTransactionId())
                               .build();
    }

    private static PaymentStatusDTO toDTO(Payment payment) {
        return PaymentStatusDTO.builder()
                               .status(payment.getStatus())
                               .errorCode(payment.getErrorCode())
                               .paymentTransactionId(payment.getPaymentTransactionId())
                               .build();
    }

    private void saveJournal(String content) {
        journalService.save(Journal.builder()
                                   .application(APP_NAME)
                                   .type(JournalType.PAYMENT)
                                   .timestamp(Util.sysdate())
                                   .content(content)
                                   .build());
    }
}
