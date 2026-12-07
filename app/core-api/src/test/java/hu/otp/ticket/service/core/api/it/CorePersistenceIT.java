package hu.otp.ticket.service.core.api.it;

import static hu.otp.ticket.service.Const.BUDAPEST_ZONE_ID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.Map;

import hu.otp.ticket.service.core.api.model.BankCard;
import hu.otp.ticket.service.core.api.model.Payment;
import hu.otp.ticket.service.core.api.model.PaymentLock;
import hu.otp.ticket.service.core.api.model.PaymentStatus;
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

    private static final String USER_TOKEN =
            "dGVzenQuYWxhZGFyQG90cG1vYmlsLmNvbSYxMDAwJkY2N0My"
            + "QkNCRkNGQTMwRkNDQjM2RjcyRENBMjJBODE3";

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
        LocalDate expectedValidTo = LocalDate.now(BUDAPEST_ZONE_ID).plusYears(3).withDayOfMonth(1);

        BankCard card = bankCardRepository.findByCardId(CARD_ID).orElseThrow();

        assertEquals(0, new BigDecimal("1000").compareTo(card.getAmount()));
        assertEquals(Currency.HUF, card.getCurrency());
        assertEquals(expectedValidTo, card.getValidTo().withZoneSameInstant(BUDAPEST_ZONE_ID).toLocalDate());
    }

    @Test
    void shouldStoreCurrencyNameAndCardIdentifierWhenPaymentIsSaved() {
        Payment payment = newPayment("it-payment-0001");

        paymentRepository.saveAndFlush(payment);

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "select AMOUNT, CURRENCY, CARD_ID from PAYMENT where PAYMENT_TRANSACTION_ID = ?", "it-payment-0001");
        assertEquals(0, new BigDecimal("500").compareTo((BigDecimal) row.get("AMOUNT")));
        assertEquals("HUF", row.get("CURRENCY"));
        assertEquals(CARD_ID, row.get("CARD_ID"));
    }

    @Test
    void shouldReloadPaymentWithCurrencyAndCardWhenPaymentIsSaved() {
        Long paymentId = paymentRepository.saveAndFlush(newPayment("it-payment-0002")).getId();
        entityManager.clear();

        Payment reloaded = paymentRepository.findById(paymentId).orElseThrow();

        assertEquals(Currency.HUF, reloaded.getCurrency());
        assertEquals(CARD_ID, reloaded.getCardId());
        assertEquals(PaymentStatus.PAID, reloaded.getStatus());
    }

    private Payment newPayment(String transactionId) {
        return Payment.builder()
                      .userId(USER_ID)
                      .cardId(CARD_ID)
                      .amount(new BigDecimal("500"))
                      .currency(Currency.HUF)
                      .paymentTransactionId(transactionId)
                      .transactionTime(PAID_AT)
                      .status(PaymentStatus.PAID)
                      .updatedAt(PAID_AT)
                      .build();
    }

    @Test
    void shouldStoreVoidedPaymentWithoutCardWhenInsertedNatively() {
        paymentRepository.insert(Payment.builder().paymentTransactionId("it-payment-0003").status(PaymentStatus.VOIDED).build());

        Payment stored = paymentRepository.findByPaymentTransactionId("it-payment-0003").orElseThrow();

        assertEquals(PaymentStatus.VOIDED, stored.getStatus());
        assertNull(stored.getCardId());
        assertNotNull(stored.getTransactionTime());
        assertNotNull(stored.getUpdatedAt());
    }

    @Test
    void shouldExpireLockAfterItsTtlWhenLockIsInserted() {
        paymentLockRepository.insert(PaymentLock.builder().transactionId("it-lock-0001").cardId(CARD_ID).userId(USER_ID)
                                                .owner("owner-1").build(), 60L);

        PaymentLock lock = paymentLockRepository.findAll().stream()
                                                .filter(l -> "it-lock-0001".equals(l.getTransactionId()))
                                                .findFirst()
                                                .orElseThrow();

        assertEquals(60L, Duration.between(lock.getCreatedAt(), lock.getExpiresAt()).toSeconds());
        assertEquals(1L, paymentLockRepository.countActive("it-lock-0001"));
        assertEquals(0, paymentLockRepository.deleteExpired("it-lock-0001"));
        assertEquals(0, paymentLockRepository.deleteExpiredOfCard(CARD_ID, USER_ID));
        assertEquals(0, paymentLockRepository.deleteOwned("it-lock-0001", "owner-2"));
        assertEquals(1, paymentLockRepository.deleteOwned("it-lock-0001", "owner-1"));
        assertEquals(0L, paymentLockRepository.countActive("it-lock-0001"));
    }
}
