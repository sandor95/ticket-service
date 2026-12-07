package hu.otp.ticket.service.core.api.payment;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.util.Optional;

import hu.otp.ticket.service.core.api.model.Payment;
import hu.otp.ticket.service.core.api.model.PaymentStatus;
import hu.otp.ticket.service.core.api.payment.exception.PaymentStatusConflictException;
import hu.otp.ticket.service.core.api.payment.model.PaymentStatusDTO;
import hu.otp.ticket.service.core.api.persistentlayer.BankCardRepository;
import hu.otp.ticket.service.core.api.persistentlayer.PaymentLockRepository;
import hu.otp.ticket.service.core.api.persistentlayer.PaymentRepository;
import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalType;
import hu.otp.ticket.service.model.Currency;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PaymentStatusServiceImplTest {

    static final String TRANSACTION_ID = "tx-4";

    static final String CARD_ID = "C0004";

    @Mock
    PaymentRepository paymentRepository;

    @Mock
    PaymentLockRepository lockRepository;

    @Mock
    BankCardRepository bankCardRepository;

    @Mock
    PaymentLockService lockService;

    @Mock
    JournalService journalService;

    @Mock
    PlatformTransactionManager transactionManager;

    PaymentStatusServiceImpl service;

    @BeforeEach
    void setUp() {
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new PaymentStatusServiceImpl(paymentRepository, lockRepository, bankCardRepository, lockService,
                                               journalService, transactionManager, new PaymentMapperImpl());
    }

    @Test
    void shouldAnswerStoredStatusWhenPaymentIsStored() {
        // given
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID))
                .thenReturn(Optional.of(payment(PaymentStatus.REJECTED, 10101)));

        // when
        PaymentStatusDTO status = service.getStatus(TRANSACTION_ID);

        // then
        assertEquals(new PaymentStatusDTO(PaymentStatus.REJECTED, 10101, TRANSACTION_ID), status);
        verifyNoInteractions(lockService);
    }

    @Test
    void shouldAnswerInProgressWhenOnlyAnActiveLockExists() {
        // given
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID)).thenReturn(Optional.empty());
        when(lockService.isActive(TRANSACTION_ID)).thenReturn(true);

        // when
        PaymentStatusDTO status = service.getStatus(TRANSACTION_ID);

        // then
        assertEquals(new PaymentStatusDTO(PaymentStatus.IN_PROGRESS, null, TRANSACTION_ID), status);
    }

    @Test
    void shouldAnswerNotFoundWhenNeitherRowNorActiveLockExists() {
        // given
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID)).thenReturn(Optional.empty());
        when(lockService.isActive(TRANSACTION_ID)).thenReturn(false);

        // when
        PaymentStatusDTO status = service.getStatus(TRANSACTION_ID);

        // then
        assertEquals(new PaymentStatusDTO(PaymentStatus.NOT_FOUND, null, TRANSACTION_ID), status);
    }

    @Test
    void shouldStoreVoidedAndJournalWhenNothingIsStored() throws PaymentStatusConflictException {
        // given
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID))
                .thenReturn(Optional.empty(), Optional.of(payment(PaymentStatus.VOIDED, null)));
        when(lockService.isActive(TRANSACTION_ID)).thenReturn(false);

        // when
        PaymentStatusDTO status = service.voidPayment(TRANSACTION_ID);

        // then
        assertEquals(new PaymentStatusDTO(PaymentStatus.VOIDED, null, TRANSACTION_ID), status);
        InOrder inOrder = inOrder(lockRepository, paymentRepository, transactionManager);
        inOrder.verify(lockRepository).deleteExpired(TRANSACTION_ID);
        ArgumentCaptor<Payment> inserted = ArgumentCaptor.forClass(Payment.class);
        inOrder.verify(paymentRepository).insert(inserted.capture());
        inOrder.verify(transactionManager).commit(any());
        assertEquals(TRANSACTION_ID, inserted.getValue().getPaymentTransactionId());
        assertEquals(PaymentStatus.VOIDED, inserted.getValue().getStatus());
        assertNull(inserted.getValue().getCardId());
        verifyJournal("Payment voided: [" + TRANSACTION_ID + "]");
    }

    @Test
    void shouldAnswerConcurrentOutcomeWhenVoidInsertConflicts() {
        // given
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID))
                .thenReturn(Optional.empty(), Optional.of(payment(PaymentStatus.PAID, null)));
        when(lockService.isActive(TRANSACTION_ID)).thenReturn(false);
        when(paymentRepository.insert(any())).thenThrow(new DataIntegrityViolationException("duplicate"));

        // when
        PaymentStatusConflictException ex = assertThrows(PaymentStatusConflictException.class,
                                                         () -> service.voidPayment(TRANSACTION_ID));

        // then
        assertEquals(PaymentStatus.PAID, ex.getStatus().status());
        verifyNoInteractions(journalService);
    }

    @Test
    void shouldRefuseVoidWhenTransactionIsInProgress() {
        // given
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID)).thenReturn(Optional.empty());
        when(lockService.isActive(TRANSACTION_ID)).thenReturn(true);

        // when
        PaymentStatusConflictException ex = assertThrows(PaymentStatusConflictException.class,
                                                         () -> service.voidPayment(TRANSACTION_ID));

        // then
        assertEquals(new PaymentStatusDTO(PaymentStatus.IN_PROGRESS, 10109, TRANSACTION_ID), ex.getStatus());
        verify(paymentRepository, never()).insert(any());
    }

    @ParameterizedTest
    @EnumSource(value = PaymentStatus.class, names = {"REJECTED", "VOIDED"})
    void shouldAnswerIdempotentlyWhenTransactionNeverDebits(PaymentStatus stored) throws PaymentStatusConflictException {
        // given
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID)).thenReturn(Optional.of(payment(stored, 10100)));

        // when
        PaymentStatusDTO status = service.voidPayment(TRANSACTION_ID);

        // then
        assertEquals(new PaymentStatusDTO(stored, 10100, TRANSACTION_ID), status);
        verifyNoInteractions(lockService, lockRepository, journalService);
    }

    @ParameterizedTest
    @EnumSource(value = PaymentStatus.class, names = {"PAID", "REFUNDED"})
    void shouldRefuseVoidWhenTransactionDebited(PaymentStatus stored) {
        // given
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID)).thenReturn(Optional.of(payment(stored, null)));

        // when
        PaymentStatusConflictException ex = assertThrows(PaymentStatusConflictException.class,
                                                         () -> service.voidPayment(TRANSACTION_ID));

        // then
        assertEquals(new PaymentStatusDTO(stored, null, TRANSACTION_ID), ex.getStatus());
    }

    @Test
    void shouldCreditCardAndMarkRefundedWhenPaymentIsPaid() throws PaymentStatusConflictException {
        // given
        when(paymentRepository.findForUpdate(TRANSACTION_ID)).thenReturn(Optional.of(payment(PaymentStatus.PAID, null)));

        // when
        PaymentStatusDTO status = service.refund(TRANSACTION_ID);

        // then
        assertEquals(new PaymentStatusDTO(PaymentStatus.REFUNDED, null, TRANSACTION_ID), status);
        InOrder inOrder = inOrder(bankCardRepository, paymentRepository, transactionManager);
        inOrder.verify(bankCardRepository).credit(eq(CARD_ID), argThat(amount -> amount.compareTo(new BigDecimal("1500")) == 0));
        inOrder.verify(paymentRepository).markRefunded(TRANSACTION_ID);
        inOrder.verify(transactionManager).commit(any());
        verifyJournal("Payment refunded: [" + TRANSACTION_ID + "], amount: 1500 HUF, card: " + CARD_ID);
    }

    @Test
    void shouldJournalFractionalRefundWithoutTrailingZerosWhenPaymentIsPaid() throws PaymentStatusConflictException {
        // given
        Payment paid = payment(PaymentStatus.PAID, null, new BigDecimal("999.5000"));
        when(paymentRepository.findForUpdate(TRANSACTION_ID)).thenReturn(Optional.of(paid));

        // when
        service.refund(TRANSACTION_ID);

        // then
        verify(bankCardRepository).credit(eq(CARD_ID), argThat(amount -> amount.compareTo(new BigDecimal("999.5")) == 0));
        verifyJournal("Payment refunded: [" + TRANSACTION_ID + "], amount: 999.5 HUF, card: " + CARD_ID);
    }

    @Test
    void shouldAnswerRefundedWithoutCreditWhenAlreadyRefunded() throws PaymentStatusConflictException {
        // given
        when(paymentRepository.findForUpdate(TRANSACTION_ID)).thenReturn(Optional.of(payment(PaymentStatus.REFUNDED, null)));

        // when
        PaymentStatusDTO status = service.refund(TRANSACTION_ID);

        // then
        assertEquals(PaymentStatus.REFUNDED, status.status());
        verifyNoInteractions(bankCardRepository, journalService);
        verify(paymentRepository, never()).markRefunded(any());
    }

    @ParameterizedTest
    @EnumSource(value = PaymentStatus.class, names = {"REJECTED", "VOIDED"})
    void shouldRefuseRefundWhenPaymentIsNotPaid(PaymentStatus stored) {
        // given
        when(paymentRepository.findForUpdate(TRANSACTION_ID)).thenReturn(Optional.of(payment(stored, null)));

        // when
        PaymentStatusConflictException ex = assertThrows(PaymentStatusConflictException.class,
                                                         () -> service.refund(TRANSACTION_ID));

        // then
        assertEquals(stored, ex.getStatus().status());
        verifyNoInteractions(bankCardRepository, journalService);
    }

    @Test
    void shouldRefuseRefundWhenPaymentIsUnknown() {
        // given
        when(paymentRepository.findForUpdate(TRANSACTION_ID)).thenReturn(Optional.empty());

        // when
        PaymentStatusConflictException ex = assertThrows(PaymentStatusConflictException.class,
                                                         () -> service.refund(TRANSACTION_ID));

        // then
        assertEquals(new PaymentStatusDTO(PaymentStatus.NOT_FOUND, null, TRANSACTION_ID), ex.getStatus());
        assertTrue(ex.getMessage().contains(TRANSACTION_ID));
    }

    private void verifyJournal(String content) {
        ArgumentCaptor<Journal> journal = ArgumentCaptor.forClass(Journal.class);
        verify(journalService).save(journal.capture());
        assertEquals(JournalType.PAYMENT, journal.getValue().getType());
        assertEquals(content, journal.getValue().getContent());
    }

    private static Payment payment(PaymentStatus status, Integer errorCode) {
        return payment(status, errorCode, new BigDecimal("1500.0000"));
    }

    private static Payment payment(PaymentStatus status, Integer errorCode, BigDecimal amount) {
        return Payment.builder()
                      .paymentTransactionId(TRANSACTION_ID)
                      .cardId(CARD_ID)
                      .amount(amount)
                      .currency(Currency.HUF)
                      .status(status)
                      .errorCode(errorCode)
                      .build();
    }
}
