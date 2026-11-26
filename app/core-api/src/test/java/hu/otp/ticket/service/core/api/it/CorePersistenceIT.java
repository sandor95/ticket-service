package hu.otp.ticket.service.core.api.it;

import static hu.otp.ticket.service.Const.BUDAPEST_ZONE_ID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.Map;

import hu.otp.ticket.service.core.api.model.BankCard;
import hu.otp.ticket.service.core.api.model.Payment;
import hu.otp.ticket.service.core.api.model.PaymentLock;
import hu.otp.ticket.service.core.api.model.Token;
import hu.otp.ticket.service.core.api.model.User;
import hu.otp.ticket.service.core.api.persistentlayer.BankCardRepository;
import hu.otp.ticket.service.core.api.persistentlayer.DeviceRepository;
import hu.otp.ticket.service.core.api.persistentlayer.PaymentLockRepository;
import hu.otp.ticket.service.core.api.persistentlayer.PaymentRepository;
import hu.otp.ticket.service.core.api.persistentlayer.TokenRepository;
import hu.otp.ticket.service.core.api.persistentlayer.UserRepository;
import hu.otp.ticket.service.model.Currency;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class CorePersistenceIT extends IntegrationTestSupport {

    private static final Long USER_ID = 1000L;

    private static final String CARD_ID = "C0001";

    private static final String DEVICE_HASH = "F67C2BCBFCFA30FCCB36F72DCA22A817";

    private static final String USER_TOKEN = "dGVzenQuYWxhZGFyQG90cG1vYmlsLmNvbSYxMDAwJkY2N0MyQkNCRkNGQTMwRkNDQjM2RjcyRENBMjJBODE3";

    private static final ZonedDateTime PAID_AT = ZonedDateTime.of(LocalDateTime.of(2026, 11, 26, 12, 30), BUDAPEST_ZONE_ID);

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DeviceRepository deviceRepository;

    @Autowired
    private TokenRepository tokenRepository;

    @Autowired
    private BankCardRepository bankCardRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PaymentLockRepository paymentLockRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void shouldLoadUserWithCardWhenCardBelongsToUser() {
        User user = userRepository.findByUserIdAndCardIdWithCard(USER_ID, CARD_ID).orElseThrow();

        assertEquals("teszt.aladar@otpmobil.com", user.getEmail());
        assertTrue(user.getCards().stream().anyMatch(card -> CARD_ID.equals(card.getCardId())));
    }

    @Test
    void shouldTellWhetherDeviceBelongsToUserWhenDevicesAreQueried() {
        boolean ownDevice = deviceRepository.isDeviceAssignedToUser(USER_ID, DEVICE_HASH);
        boolean otherUsersDevice = deviceRepository.isDeviceAssignedToUser(2000L, DEVICE_HASH);

        assertTrue(ownDevice);
        assertFalse(otherUsersDevice);
    }

    @Test
    void shouldLoadTokenWithUserAndExpiryWhenTokenValueMatches() {
        Token token = tokenRepository.findByValue(USER_TOKEN).orElseThrow();

        assertEquals(USER_ID, token.getUser().getId());
        assertNotNull(token.getValidTo());
    }

    @Test
    void shouldLoadCardBalanceAndExpiryWhenCardIdMatches() {
        LocalDate expectedValidTo = LocalDate.of(2024, 8, 1);

        BankCard card = bankCardRepository.findByCardId(CARD_ID).orElseThrow();

        assertEquals(1000L, card.getAmount());
        assertEquals(Currency.HUF, card.getCurrency());
        assertEquals(expectedValidTo, card.getValidTo().withZoneSameInstant(BUDAPEST_ZONE_ID).toLocalDate());
    }

    @Test
    void shouldStoreCurrencyOrdinalAndCardKeyWhenPaymentIsSaved() {
        // characterizes current behavior, known defects: Payment.currency has no @Enumerated, so the ordinal is stored,
        // and PAYMENT.CARD_ID receives the BANK_CARD primary key instead of the card identifier
        Payment payment = newPayment("it-payment-0001");
        String expectedCardKey = String.valueOf(payment.getCard().getId());

        paymentRepository.saveAndFlush(payment);

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "select AMOUNT, CURRENCY, CARD_ID from PAYMENT where PAYMENT_TRANSACTION_ID = ?", "it-payment-0001");
        assertEquals(500, ((Number) row.get("AMOUNT")).intValue());
        assertEquals("0", row.get("CURRENCY"));
        assertEquals(expectedCardKey, row.get("CARD_ID"));
    }

    @Test
    void shouldFailWhenStoredPaymentIsReloaded() {
        // characterizes current behavior, known defect: the stored ordinal character cannot be read back as the enum
        Long paymentId = paymentRepository.saveAndFlush(newPayment("it-payment-0002")).getId();
        entityManager.clear();

        assertThrows(ArrayIndexOutOfBoundsException.class, () -> paymentRepository.findById(paymentId));
    }

    private Payment newPayment(String transactionId) {
        User user = userRepository.findById(USER_ID).orElseThrow();
        BankCard card = bankCardRepository.findByCardId(CARD_ID).orElseThrow();
        return Payment.builder()
                      .user(user)
                      .card(card)
                      .amount(500L)
                      .currency(Currency.HUF)
                      .paymentTransactionId(transactionId)
                      .transactionTime(PAID_AT)
                      .build();
    }

    @Test
    void shouldFindPaymentLockWhenLockIsSaved() {
        PaymentLock lock = PaymentLock.builder()
                                      .userId(USER_ID)
                                      .cardId(CARD_ID)
                                      .transactionId("it-lock-0001")
                                      .createdAt(PAID_AT)
                                      .build();

        paymentLockRepository.saveAndFlush(lock);
        entityManager.clear();

        PaymentLock reloaded = paymentLockRepository.findByUserIdAndCardIdAndTransactionId(USER_ID, CARD_ID, "it-lock-0001")
                                                    .orElseThrow();
        assertEquals(PAID_AT.toInstant(), reloaded.getCreatedAt().toInstant());
    }
}
