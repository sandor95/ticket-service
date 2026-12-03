package hu.otp.ticket.service.core.api.payment.exception;

import java.util.Arrays;
import java.util.Objects;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@RequiredArgsConstructor
public enum PaymentError {
    USER_CARD_RELATION_MISMATCH(10100, HttpStatus.BAD_REQUEST),
    CARD_LIMIT_EXCEEDS(10101, HttpStatus.BAD_REQUEST),
    CARD_EXPIRED(10102, HttpStatus.BAD_REQUEST),
    CARD_NOT_FOUND(10103, HttpStatus.BAD_REQUEST),
    INVALID_PARAMETERS(10104, HttpStatus.BAD_REQUEST),
    CURRENCY_MISMATCH(10105, HttpStatus.BAD_REQUEST),
    SERVER_ERROR(10106, HttpStatus.BAD_REQUEST),
    PAYMENT_VOIDED(10107, HttpStatus.CONFLICT),
    PAYMENT_REFUNDED(10108, HttpStatus.CONFLICT),
    PAYMENT_IN_PROGRESS(10109, HttpStatus.CONFLICT),
    CARD_PAYMENT_IN_PROGRESS(10110, HttpStatus.CONFLICT);

    public final Integer errorCode;

    public final HttpStatus httpStatus;

    public static PaymentError of(Integer errorCode) {
        return Arrays.stream(values())
                     .filter(error -> Objects.equals(error.errorCode, errorCode))
                     .findFirst()
                     .orElse(SERVER_ERROR);
    }
}
