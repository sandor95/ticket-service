package hu.otp.ticket.service.core.api.payment;

import static hu.otp.ticket.service.core.api.payment.exception.PaymentError.*;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoField;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;

import hu.otp.ticket.service.core.api.model.BankCard;
import hu.otp.ticket.service.core.api.model.Payment;
import hu.otp.ticket.service.core.api.model.PaymentStatus;
import hu.otp.ticket.service.core.api.payment.exception.PaymentError;
import hu.otp.ticket.service.core.api.payment.model.PaymentRequestDTO;
import hu.otp.ticket.service.core.api.persistentlayer.BankCardRepository;
import hu.otp.ticket.service.core.api.persistentlayer.PaymentRepository;
import hu.otp.ticket.service.core.api.persistentlayer.UserGateway;
import hu.otp.ticket.service.util.MoneyRules;
import hu.otp.ticket.service.util.Util;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@RequiredArgsConstructor
@Component
public class PaymentProcessor {

    private final UserGateway userGateway;

    private final BankCardRepository bankCardRepository;

    private final PaymentRepository paymentRepository;

    // NOTE: the timeout keeps the processing shorter than the payment lock's TTL (60 s), so a lock never expires
    // while its payment can still commit
    @Transactional(isolation = Isolation.READ_COMMITTED, timeout = 30, rollbackFor = Exception.class)
    public Payment process(PaymentRequestDTO request) {
        String transactionId = request.paymentTransactionId();
        Optional<Payment> stored = paymentRepository.findByPaymentTransactionId(transactionId);
        if (stored.isPresent()) {
            log.info("Payment {} was stored meanwhile with status {}", transactionId, stored.get().getStatus());
            return stored.get();
        }
        Optional<PaymentError> rejection = check(request);
        if (rejection.isEmpty() && bankCardRepository.debit(request.cardId(), request.amount()) == 0) {
            rejection = Optional.of(CARD_LIMIT_EXCEEDS);
        }
        return store(request, rejection.map(error -> error.errorCode).orElse(null));
    }

    private Payment store(PaymentRequestDTO request, Integer errorCode) {
        String transactionId = request.paymentTransactionId();
        PaymentStatus status = errorCode == null ? PaymentStatus.PAID : PaymentStatus.REJECTED;
        paymentRepository.insert(Payment.builder()
                                        .paymentTransactionId(transactionId)
                                        .userId(request.userId())
                                        .cardId(request.cardId())
                                        .amount(request.amount())
                                        .currency(request.currency())
                                        .status(status)
                                        .errorCode(errorCode)
                                        .build());
        log.info("Payment {} stored with status {} and error code {}", transactionId, status, errorCode);
        return paymentRepository.findByPaymentTransactionId(transactionId).orElseThrow();
    }

    private Optional<PaymentError> check(PaymentRequestDTO request) {
        // NOTE: the controller rejects it too; without this guard a non-positive amount would credit the card on debit
        if (!MoneyRules.isValidAmount(request.amount(), request.currency())) {
            return Optional.of(INVALID_PARAMETERS);
        }
        Optional<BankCard> card = userGateway.getUserWithBankCardByCardId(request.userId(), request.cardId())
                                             .flatMap(user -> user.getCards().stream()
                                                                  .filter(c -> Objects.equals(request.cardId(), c.getCardId()))
                                                                  .findFirst());
        if (card.isEmpty()) {
            return Optional.of(USER_CARD_RELATION_MISMATCH);
        }
        if (isExpired(card.get())) {
            return Optional.of(CARD_EXPIRED);
        }
        if (card.get().getCurrency() != request.currency()) {
            return Optional.of(CURRENCY_MISMATCH);
        }
        return Optional.empty();
    }

    private boolean isExpired(BankCard card) {
        return startOfMonth(Util.sysdate()).isAfter(startOfMonth(card.getValidTo()));
    }

    private ZonedDateTime startOfMonth(ZonedDateTime time) {
        return time.with(ChronoField.DAY_OF_MONTH, 1L).truncatedTo(ChronoUnit.DAYS);
    }
}
