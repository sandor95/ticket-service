package hu.otp.ticket.service.core.api.payment;

import static hu.otp.ticket.service.core.api.payment.exception.PaymentError.CARD_PAYMENT_IN_PROGRESS;
import static hu.otp.ticket.service.core.api.payment.exception.PaymentError.PAYMENT_IN_PROGRESS;

import java.time.Duration;

import hu.otp.ticket.service.core.api.model.PaymentLock;
import hu.otp.ticket.service.core.api.payment.exception.PaymentException;
import hu.otp.ticket.service.core.api.persistentlayer.PaymentLockRepository;
import hu.otp.ticket.service.util.Util;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
public class PaymentLockServiceImpl implements PaymentLockService {

    private final PaymentLockRepository lockRepository;

    private final TransactionTemplate newTransaction;

    private final long ttlSeconds;

    public PaymentLockServiceImpl(PaymentLockRepository lockRepository, PlatformTransactionManager transactionManager,
                                  @Value("${core-api.payment-lock-ttl:60s}") Duration ttl) {
        this.lockRepository = lockRepository;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // NOTE: READ COMMITTED takes no gap locks, so parallel lock attempts conflict on the unique keys only
        this.newTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.ttlSeconds = ttl.toSeconds();
    }

    @Override
    public String lock(String transactionId, String cardId, Long userId) throws PaymentException {
        PaymentLock lock = PaymentLock.builder()
                                      .transactionId(transactionId)
                                      .cardId(cardId)
                                      .userId(userId)
                                      .owner(Util.randomUuid())
                                      .build();
        try {
            newTransaction.executeWithoutResult(status -> {
                lockRepository.deleteExpired(transactionId);
                lockRepository.deleteExpiredOfCard(cardId, userId);
                lockRepository.insert(lock, ttlSeconds);
            });
            log.debug("Payment lock taken for transaction {}, card {}", transactionId, cardId);
            return lock.getOwner();
        } catch (DataIntegrityViolationException | PessimisticLockingFailureException ex) {
            throw refused(transactionId, cardId);
        }
    }

    private PaymentException refused(String transactionId, String cardId) {
        boolean ownLock = isActive(transactionId);
        log.warn("Payment lock refused for transaction {}, card {}: {}", transactionId, cardId,
                 ownLock ? "this transaction is in progress" : "another payment of the card is in progress");
        return new PaymentException(ownLock ? PAYMENT_IN_PROGRESS : CARD_PAYMENT_IN_PROGRESS, transactionId);
    }

    @Override
    public void unlock(String transactionId, String owner) {
        newTransaction.executeWithoutResult(status -> lockRepository.deleteOwned(transactionId, owner));
        log.debug("Payment lock released for transaction {}", transactionId);
    }

    @Override
    public boolean isActive(String transactionId) {
        return lockRepository.countActive(transactionId) > 0;
    }
}
