package hu.otp.ticket.service.core.api.payment;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.time.Duration;

import hu.otp.ticket.service.core.api.model.PaymentLock;
import hu.otp.ticket.service.core.api.payment.exception.PaymentError;
import hu.otp.ticket.service.core.api.payment.exception.PaymentException;
import hu.otp.ticket.service.core.api.persistentlayer.PaymentLockRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

@ExtendWith(MockitoExtension.class)
class PaymentLockServiceImplTest {

    static final String TRANSACTION_ID = "tx-3";

    static final String CARD_ID = "C0003";

    static final Long USER_ID = 3000L;

    @Mock
    PaymentLockRepository lockRepository;

    @Mock
    PlatformTransactionManager transactionManager;

    PaymentLockServiceImpl lockService;

    @BeforeEach
    void setUp() {
        lockService = new PaymentLockServiceImpl(lockRepository, transactionManager, Duration.ofSeconds(60));
    }

    @Test
    void shouldReplaceExpiredLocksAndInsertInOwnTransactionWhenLocking() throws PaymentException {
        // given
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        // when
        final String owner = lockService.lock(TRANSACTION_ID, CARD_ID, USER_ID);

        // then
        ArgumentCaptor<PaymentLock> lock = ArgumentCaptor.forClass(PaymentLock.class);
        InOrder inOrder = inOrder(lockRepository, transactionManager);
        inOrder.verify(lockRepository).deleteExpired(TRANSACTION_ID);
        inOrder.verify(lockRepository).deleteExpiredOfCard(CARD_ID, USER_ID);
        inOrder.verify(lockRepository).insert(lock.capture(), eq(60L));
        inOrder.verify(transactionManager).commit(any());
        assertEquals(TRANSACTION_ID, lock.getValue().getTransactionId());
        assertEquals(CARD_ID, lock.getValue().getCardId());
        assertEquals(USER_ID, lock.getValue().getUserId());
        assertEquals(owner, lock.getValue().getOwner());
        assertEquals(36, owner.length());
        ArgumentCaptor<TransactionDefinition> definition = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(transactionManager).getTransaction(definition.capture());
        assertEquals(TransactionDefinition.PROPAGATION_REQUIRES_NEW, definition.getValue().getPropagationBehavior());
        assertEquals(TransactionDefinition.ISOLATION_READ_COMMITTED, definition.getValue().getIsolationLevel());
    }

    @Test
    void shouldAnswerTransactionInProgressWhenOwnLockIsActive() {
        // given
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(lockRepository.insert(any(), eq(60L))).thenThrow(new DataIntegrityViolationException("duplicate"));
        when(lockRepository.countActive(TRANSACTION_ID)).thenReturn(1L);

        // when
        PaymentException ex = assertThrows(PaymentException.class,
                                           () -> lockService.lock(TRANSACTION_ID, CARD_ID, USER_ID));

        // then
        assertEquals(PaymentError.PAYMENT_IN_PROGRESS, ex.getPaymentError());
        assertEquals(TRANSACTION_ID, ex.getPaymentTransactionId());
        verify(transactionManager).rollback(any());
    }

    @Test
    void shouldAnswerCardPaymentInProgressWhenAnotherTransactionHoldsTheCard() {
        // given
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(lockRepository.insert(any(), eq(60L))).thenThrow(new DataIntegrityViolationException("duplicate"));
        when(lockRepository.countActive(TRANSACTION_ID)).thenReturn(0L);

        // when
        PaymentException ex = assertThrows(PaymentException.class,
                                           () -> lockService.lock(TRANSACTION_ID, CARD_ID, USER_ID));

        // then
        assertEquals(PaymentError.CARD_PAYMENT_IN_PROGRESS, ex.getPaymentError());
    }

    @Test
    void shouldAnswerCardPaymentInProgressWhenLockAttemptDeadlocks() {
        // given
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(lockRepository.insert(any(), eq(60L))).thenThrow(new DeadlockLoserDataAccessException("deadlock", null));
        when(lockRepository.countActive(TRANSACTION_ID)).thenReturn(0L);

        // when
        PaymentException ex = assertThrows(PaymentException.class,
                                           () -> lockService.lock(TRANSACTION_ID, CARD_ID, USER_ID));

        // then
        assertEquals(PaymentError.CARD_PAYMENT_IN_PROGRESS, ex.getPaymentError());
        verify(transactionManager).rollback(any());
    }

    @Test
    void shouldDeleteOwnLockInOwnTransactionWhenUnlocking() {
        // given
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        // when
        lockService.unlock(TRANSACTION_ID, "owner-1");

        // then
        verify(lockRepository).deleteOwned(TRANSACTION_ID, "owner-1");
        verify(transactionManager).commit(any());
    }

    @Test
    void shouldTellWhetherLockIsActive() {
        // given
        when(lockRepository.countActive(TRANSACTION_ID)).thenReturn(1L, 0L);

        // when
        boolean first = lockService.isActive(TRANSACTION_ID);
        boolean second = lockService.isActive(TRANSACTION_ID);

        // then
        assertTrue(first);
        assertFalse(second);
    }
}
