package hu.otp.ticket.service.core.api.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import hu.otp.ticket.service.core.api.model.BankCard;
import hu.otp.ticket.service.core.api.model.Payment;
import hu.otp.ticket.service.core.api.model.PaymentStatus;
import hu.otp.ticket.service.core.api.model.User;
import hu.otp.ticket.service.core.api.payment.model.PaymentRequestDTO;
import hu.otp.ticket.service.core.api.persistentlayer.BankCardRepository;
import hu.otp.ticket.service.core.api.persistentlayer.PaymentRepository;
import hu.otp.ticket.service.core.api.persistentlayer.UserGateway;
import hu.otp.ticket.service.model.Currency;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatcher;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PaymentProcessorTest {

    static final String TRANSACTION_ID = "tx-2";

    static final String CARD_ID = "C0002";

    static final Long USER_ID = 2000L;

    static final BigDecimal AMOUNT = new BigDecimal("700");

    static final PaymentRequestDTO REQUEST = PaymentRequestDTO.builder()
                                                              .userId(USER_ID)
                                                              .cardId(CARD_ID)
                                                              .amount(AMOUNT)
                                                              .currency(Currency.HUF)
                                                              .paymentTransactionId(TRANSACTION_ID)
                                                              .build();

    @Mock
    UserGateway userGateway;

    @Mock
    BankCardRepository bankCardRepository;

    @Mock
    PaymentRepository paymentRepository;

    @Spy
    PaymentMapper paymentMapper = new PaymentMapperImpl();

    @InjectMocks
    PaymentProcessor processor;

    @Test
    void shouldDebitAndStorePaidWhenCardIsValid() {
        // given
        Payment stored = Payment.builder().paymentTransactionId(TRANSACTION_ID).build();
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID))
                .thenReturn(Optional.empty(), Optional.of(stored));
        when(userGateway.getUserWithBankCardByCardId(USER_ID, CARD_ID))
                .thenReturn(Optional.of(user(card(CARD_ID, ZonedDateTime.now().plusYears(1), Currency.HUF))));
        when(bankCardRepository.debit(eq(CARD_ID), argThat(amountOf(AMOUNT)))).thenReturn(1);

        // when
        Payment result = processor.process(REQUEST);

        // then
        assertSame(stored, result);
        verifyInserted(PaymentStatus.PAID, null);
    }

    @Test
    void shouldStoreRejectionWhenBalanceIsTooLow() {
        // given
        stubStoredAfterInsert();
        when(userGateway.getUserWithBankCardByCardId(USER_ID, CARD_ID))
                .thenReturn(Optional.of(user(card(CARD_ID, ZonedDateTime.now(), Currency.HUF))));
        when(bankCardRepository.debit(eq(CARD_ID), argThat(amountOf(AMOUNT)))).thenReturn(0);

        // when
        processor.process(REQUEST);

        // then
        verifyInserted(PaymentStatus.REJECTED, 10101);
    }

    @Test
    void shouldStoreRejectionWithoutDebitWhenCardIsNotTheUsers() {
        // given
        stubStoredAfterInsert();
        when(userGateway.getUserWithBankCardByCardId(USER_ID, CARD_ID)).thenReturn(Optional.empty());

        // when
        processor.process(REQUEST);

        // then
        verifyInserted(PaymentStatus.REJECTED, 10100);
        verifyNoInteractions(bankCardRepository);
    }

    @Test
    void shouldStoreRejectionWhenLoadedUserHasNoSuchCard() {
        // given
        stubStoredAfterInsert();
        when(userGateway.getUserWithBankCardByCardId(USER_ID, CARD_ID))
                .thenReturn(Optional.of(user(card("C9999", ZonedDateTime.now(), Currency.HUF))));

        // when
        processor.process(REQUEST);

        // then
        verifyInserted(PaymentStatus.REJECTED, 10100);
        verifyNoInteractions(bankCardRepository);
    }

    @Test
    void shouldStoreRejectionWithoutDebitWhenCardIsExpired() {
        // given
        stubStoredAfterInsert();
        when(userGateway.getUserWithBankCardByCardId(USER_ID, CARD_ID))
                .thenReturn(Optional.of(user(card(CARD_ID, ZonedDateTime.now().minusMonths(1), Currency.HUF))));

        // when
        processor.process(REQUEST);

        // then
        verifyInserted(PaymentStatus.REJECTED, 10102);
        verifyNoInteractions(bankCardRepository);
    }

    @Test
    void shouldStoreRejectionWithoutDebitWhenCurrencyDiffers() {
        // given
        stubStoredAfterInsert();
        when(userGateway.getUserWithBankCardByCardId(USER_ID, CARD_ID))
                .thenReturn(Optional.of(user(card(CARD_ID, ZonedDateTime.now(), null))));

        // when
        processor.process(REQUEST);

        // then
        verifyInserted(PaymentStatus.REJECTED, 10105);
        verifyNoInteractions(bankCardRepository);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0", "-700", "0.001", "10000000000000"})
    void shouldStoreRejectionWithoutDebitWhenAmountIsInvalid(BigDecimal amount) {
        // given
        stubStoredAfterInsert();
        PaymentRequestDTO request = PaymentRequestDTO.builder()
                                                     .userId(USER_ID)
                                                     .cardId(CARD_ID)
                                                     .amount(amount)
                                                     .currency(Currency.HUF)
                                                     .paymentTransactionId(TRANSACTION_ID)
                                                     .build();

        // when
        processor.process(request);

        // then
        ArgumentCaptor<Payment> inserted = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository).insert(inserted.capture());
        assertEquals(PaymentStatus.REJECTED, inserted.getValue().getStatus());
        assertEquals(10104, inserted.getValue().getErrorCode());
        assertEquals(amount, inserted.getValue().getAmount());
        verifyNoInteractions(userGateway, bankCardRepository);
    }

    @Test
    void shouldDebitFractionalAmountExactlyWhenItFitsTheCurrencyScale() {
        // given
        stubStoredAfterInsert();
        BigDecimal amount = new BigDecimal("999.50");
        when(userGateway.getUserWithBankCardByCardId(USER_ID, CARD_ID))
                .thenReturn(Optional.of(user(card(CARD_ID, ZonedDateTime.now().plusYears(1), Currency.HUF))));
        when(bankCardRepository.debit(eq(CARD_ID), argThat(amountOf(new BigDecimal("999.5"))))).thenReturn(1);

        // when
        processor.process(PaymentRequestDTO.builder().userId(USER_ID).cardId(CARD_ID).amount(amount)
                                           .currency(Currency.HUF).paymentTransactionId(TRANSACTION_ID).build());

        // then
        ArgumentCaptor<Payment> inserted = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository).insert(inserted.capture());
        assertEquals(PaymentStatus.PAID, inserted.getValue().getStatus());
        assertEquals(0, amount.compareTo(inserted.getValue().getAmount()));
    }

    @Test
    void shouldReturnStoredPaymentWithoutDebitWhenStoredMeanwhile() {
        // given
        Payment stored = Payment.builder().paymentTransactionId(TRANSACTION_ID).build();
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID)).thenReturn(Optional.of(stored));

        // when
        Payment result = processor.process(REQUEST);

        // then
        assertSame(stored, result);
        verify(paymentRepository, never()).insert(any());
        verifyNoInteractions(userGateway, bankCardRepository);
    }

    private void verifyInserted(PaymentStatus status, Integer errorCode) {
        ArgumentCaptor<Payment> inserted = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository).insert(inserted.capture());
        Payment payment = inserted.getValue();
        assertEquals(TRANSACTION_ID, payment.getPaymentTransactionId());
        assertEquals(USER_ID, payment.getUserId());
        assertEquals(CARD_ID, payment.getCardId());
        assertEquals(AMOUNT, payment.getAmount());
        assertEquals(Currency.HUF, payment.getCurrency());
        assertEquals(status, payment.getStatus());
        assertEquals(errorCode, payment.getErrorCode());
    }

    private static ArgumentMatcher<BigDecimal> amountOf(BigDecimal expected) {
        return actual -> actual != null && actual.compareTo(expected) == 0;
    }

    private void stubStoredAfterInsert() {
        when(paymentRepository.findByPaymentTransactionId(TRANSACTION_ID))
                .thenReturn(Optional.empty(), Optional.of(Payment.builder().build()));
    }

    private static BankCard card(String cardId, ZonedDateTime validTo, Currency currency) {
        return BankCard.builder().cardId(cardId).validTo(validTo).currency(currency).amount(new BigDecimal("10000")).build();
    }

    private static User user(BankCard card) {
        Set<BankCard> cards = new HashSet<>();
        cards.add(card);
        User user = User.builder().build();
        user.setCards(cards);
        return user;
    }
}
