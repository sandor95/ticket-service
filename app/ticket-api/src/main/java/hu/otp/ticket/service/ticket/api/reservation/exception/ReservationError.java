package hu.otp.ticket.service.ticket.api.reservation.exception;

import java.util.Map;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@RequiredArgsConstructor
public enum ReservationError {

    EVENT_NOT_EXISTS(20001, HttpStatus.BAD_REQUEST),
    SEAT_NOT_EXISTS(20002, HttpStatus.BAD_REQUEST),
    SEAT_RESERVED(20010, HttpStatus.BAD_REQUEST),
    EVENT_STARTED(20011, HttpStatus.BAD_REQUEST),
    PURCHASE_IN_PROGRESS(20012, HttpStatus.CONFLICT),
    PARTNER_NOT_AVAILABLE(20404, HttpStatus.SERVICE_UNAVAILABLE),
    CARD_NOT_OWNED(10100, HttpStatus.BAD_REQUEST),
    CARD_LIMIT(10101, HttpStatus.BAD_REQUEST),
    CARD_EXPIRED(10102, HttpStatus.BAD_REQUEST),
    CARD_PAYMENT_IN_PROGRESS(10110, HttpStatus.CONFLICT),
    TOKEN_MISSING(10050, HttpStatus.UNAUTHORIZED),
    TOKEN_INVALID(10051, HttpStatus.UNAUTHORIZED),
    UNKNOWN_ERROR(20999, HttpStatus.BAD_REQUEST),
    OUTCOME_PENDING(20999, HttpStatus.ACCEPTED),
    CORE_NOT_AVAILABLE(20999, HttpStatus.SERVICE_UNAVAILABLE),
    PARTNER_UNAUTHORIZED(20999, HttpStatus.INTERNAL_SERVER_ERROR);

    public final Integer errorCode;

    public final HttpStatus status;

    private static final Map<ReservationError, Set<Integer>> CORE_API_ERRORS_MAPPING = Map.of(
            ReservationError.UNKNOWN_ERROR, Set.of(10103, 10104, 10105, 10106),
            ReservationError.CARD_NOT_OWNED, Set.of(10100),
            ReservationError.CARD_LIMIT, Set.of(10101),
            ReservationError.CARD_EXPIRED, Set.of(10102),
            ReservationError.CARD_PAYMENT_IN_PROGRESS, Set.of(10110),
            ReservationError.TOKEN_MISSING, Set.of(10050),
            ReservationError.TOKEN_INVALID, Set.of(10051)
    );

    private static final Map<Integer, ReservationError> PARTNER_ERRORS_MAPPING = Map.of(
            90001, EVENT_NOT_EXISTS,
            90002, SEAT_NOT_EXISTS,
            90010, SEAT_RESERVED,
            90090, EVENT_STARTED
    );

    public static ReservationError getErrorFromCoreApiError(Integer coreApiErrorCode) {
        if (coreApiErrorCode == null) {
            return UNKNOWN_ERROR;
        }
        return CORE_API_ERRORS_MAPPING.entrySet().stream()
                .filter(entry -> entry.getValue().contains(coreApiErrorCode))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElse(UNKNOWN_ERROR);
    }

    public static ReservationError getErrorFromPartnerError(Integer partnerErrorCode) {
        if (partnerErrorCode == null) {
            return UNKNOWN_ERROR;
        }
        return PARTNER_ERRORS_MAPPING.getOrDefault(partnerErrorCode, UNKNOWN_ERROR);
    }

    public static ReservationError getTokenError(Integer tokenErrorCode) {
        return TOKEN_MISSING.errorCode.equals(tokenErrorCode) ? TOKEN_MISSING : TOKEN_INVALID;
    }
}
