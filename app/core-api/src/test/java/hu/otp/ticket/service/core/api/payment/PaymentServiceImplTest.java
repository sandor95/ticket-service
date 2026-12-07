package hu.otp.ticket.service.core.api.payment;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.util.Optional;

import hu.otp.ticket.service.core.api.model.Payment;
import hu.otp.ticket.service.core.api.model.PaymentStatus;
import hu.otp.ticket.service.core.api.payment.exception.PaymentError;
import hu.otp.ticket.service.core.api.payment.exception.PaymentException;
import hu.otp.ticket.service.core.api.payment.model.PaymentRequestDTO;
import hu.otp.ticket.service.core.api.persistentlayer.PaymentRepository;
import hu.otp.ticket.service.model.Currency;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

@ExtendWith(MockitoExtension.class)
class PaymentServiceImplTest {

    static final String TRANSACTION_ID = "tx-1";

    static final String CARD_ID = "C0001";

    static final Long USER_ID = 1000L;

    static final String OWNER = "lock-owner";

    static final PaymentRequestDTO REQUEST = PaymentRequestDTO.builder()
                                                              .userId(USER_ID)
                                                              .cardId(CARD_ID)
                                                              .amount(new BigDecimal("500"))
                                                              .currency(Currency.HUF)
                                                              .paymentTransactionId(TRANSACTION_ID)
                                                              .build();

    @Mock
    PaymentRepository paymentRepository;

    @Mock
    PaymentLockService lockService;

    @Mock
    PaymentProcessor paymentProcessor;

    @InjectMocks
    PaymentServiceImpl paymentService;

    @Test
    void shouldLockProcessAndUnlockWhenTransactionIsNew() throws PaymentException {
        // given
        Payment paid = payment(PaymentStatus.PAID, null);
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID)).thenReturn(Optional.empty());
        when(lockService.lock(TRANSACTION_ID, CARD_ID, USER_ID)).thenReturn(OWNER);
        when(paymentProcessor.process(REQUEST)).thenReturn(paid);

        // when
        Payment result = paymentService.pay(REQUEST);

        // then
        assertSame(paid, result);
        InOrder inOrder = inOrder(lockService, paymentProcessor);
        inOrder.verify(lockService).lock(TRANSACTION_ID, CARD_ID, USER_ID);
        inOrder.verify(paymentProcessor).process(REQUEST);
        inOrder.verify(lockService).unlock(TRANSACTION_ID, OWNER);
    }

    @Test
    void shouldReplayPaidPaymentWithoutLockWhenTransactionIsStored() throws PaymentException {
        // given
        Payment paid = payment(PaymentStatus.PAID, null);
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID)).thenReturn(Optional.of(paid));

        // when
        Payment result = paymentService.pay(REQUEST);

        // then
        assertSame(paid, result);
        verifyNoInteractions(lockService, paymentProcessor);
    }

    @ParameterizedTest
    @CsvSource({"REJECTED, 10101, CARD_LIMIT_EXCEEDS", "REJECTED, 10100, USER_CARD_RELATION_MISMATCH",
                "VOIDED, , PAYMENT_VOIDED", "REFUNDED, , PAYMENT_REFUNDED"})
    void shouldAnswerStoredOutcomeWhenTransactionIsStored(PaymentStatus status, Integer errorCode, PaymentError expected) {
        // given
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID))
                .thenReturn(Optional.of(payment(status, errorCode)));

        // when
        PaymentException ex = assertThrows(PaymentException.class, () -> paymentService.pay(REQUEST));

        // then
        assertEquals(expected, ex.getPaymentError());
        assertEquals(TRANSACTION_ID, ex.getPaymentTransactionId());
        verifyNoInteractions(lockService, paymentProcessor);
    }

    @Test
    void shouldAnswerRejectionAndUnlockWhenProcessorRejects() throws PaymentException {
        // given
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID)).thenReturn(Optional.empty());
        when(paymentProcessor.process(REQUEST)).thenReturn(payment(PaymentStatus.REJECTED, 10102));

        // when
        PaymentException ex = assertThrows(PaymentException.class, () -> paymentService.pay(REQUEST));

        // then
        assertEquals(PaymentError.CARD_EXPIRED, ex.getPaymentError());
        verify(lockService).unlock(TRANSACTION_ID, null);
    }

    @Test
    void shouldNotProcessWhenLockIsRefused() throws PaymentException {
        // given
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID)).thenReturn(Optional.empty());
        doThrow(new PaymentException(PaymentError.CARD_PAYMENT_IN_PROGRESS, TRANSACTION_ID))
                .when(lockService).lock(TRANSACTION_ID, CARD_ID, USER_ID);

        // when
        PaymentException ex = assertThrows(PaymentException.class, () -> paymentService.pay(REQUEST));

        // then
        assertEquals(PaymentError.CARD_PAYMENT_IN_PROGRESS, ex.getPaymentError());
        verifyNoInteractions(paymentProcessor);
        verify(lockService, never()).unlock(any(), any());
    }

    @Test
    void shouldReplayConcurrentlyStoredOutcomeWhenInsertConflicts() {
        // given
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID))
                .thenReturn(Optional.empty(), Optional.of(payment(PaymentStatus.VOIDED, null)));
        when(paymentProcessor.process(REQUEST)).thenThrow(new DataIntegrityViolationException("duplicate"));

        // when
        PaymentException ex = assertThrows(PaymentException.class, () -> paymentService.pay(REQUEST));

        // then
        assertEquals(PaymentError.PAYMENT_VOIDED, ex.getPaymentError());
        verify(lockService).unlock(TRANSACTION_ID, null);
    }

    @Test
    void shouldRethrowConflictWhenNoOutcomeIsStored() {
        // given
        DataIntegrityViolationException conflict = new DataIntegrityViolationException("other key");
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID)).thenReturn(Optional.empty());
        when(paymentProcessor.process(REQUEST)).thenThrow(conflict);

        // when
        DataIntegrityViolationException ex = assertThrows(DataIntegrityViolationException.class,
                                                          () -> paymentService.pay(REQUEST));

        // then
        assertSame(conflict, ex);
        verify(lockService).unlock(TRANSACTION_ID, null);
    }

    @Test
    void shouldUnlockWhenProcessingFailsTechnically() {
        // given
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID)).thenReturn(Optional.empty());
        when(paymentProcessor.process(REQUEST)).thenThrow(new IllegalStateException("database down"));

        // when
        assertThrows(IllegalStateException.class, () -> paymentService.pay(REQUEST));

        // then
        verify(lockService).unlock(TRANSACTION_ID, null);
    }

    @Test
    void shouldFailWhenStoredStatusIsNotAnOutcome() {
        // given
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID))
                .thenReturn(Optional.of(payment(PaymentStatus.IN_PROGRESS, null)));

        // when
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> paymentService.pay(REQUEST));

        // then
        assertTrue(ex.getMessage().contains("IN_PROGRESS"));
    }

    private static Payment payment(PaymentStatus status, Integer errorCode) {
        return Payment.builder()
                      .paymentTransactionId(TRANSACTION_ID)
                      .status(status)
                      .errorCode(errorCode)
                      .build();
    }
}
