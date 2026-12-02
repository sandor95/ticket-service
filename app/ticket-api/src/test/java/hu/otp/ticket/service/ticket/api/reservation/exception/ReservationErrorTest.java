package hu.otp.ticket.service.ticket.api.reservation.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;

class ReservationErrorTest {

    @ParameterizedTest
    @CsvSource({"10050,TOKEN_MISSING", "10051,TOKEN_INVALID", "10101,CARD_LIMIT", "10102,CARD_EXPIRED",
        "10100,CARD_NOT_OWNED", "10103,UNKNOWN_ERROR", "10104,UNKNOWN_ERROR", "10105,UNKNOWN_ERROR", "99999,UNKNOWN_ERROR"})
    void shouldMapTheCoreApiErrorCode(int coreCode, ReservationError expected) {
        assertEquals(expected, ReservationError.getErrorFromCoreApiError(coreCode));
    }

    @Test
    void shouldMapMissingCoreApiErrorCodeToUnknownError() {
        assertEquals(ReservationError.UNKNOWN_ERROR, ReservationError.getErrorFromCoreApiError(null));
    }

    @ParameterizedTest
    @CsvSource({"90001,EVENT_NOT_EXISTS,20001", "90002,SEAT_NOT_EXISTS,20002", "90010,SEAT_RESERVED,20010",
        "90090,EVENT_STARTED,20011", "90401,UNKNOWN_ERROR,20999"})
    void shouldMapThePartnerErrorCode(int partnerCode, ReservationError expected, int ticketApiCode) {
        ReservationError error = ReservationError.getErrorFromPartnerError(partnerCode);

        assertEquals(expected, error);
        assertEquals(ticketApiCode, error.errorCode);
    }

    @Test
    void shouldMapMissingPartnerErrorCodeToUnknownError() {
        assertEquals(ReservationError.UNKNOWN_ERROR, ReservationError.getErrorFromPartnerError(null));
    }

    @Test
    void shouldAnswerTokenErrorsWithUnauthorized() {
        assertEquals(ReservationError.TOKEN_MISSING, ReservationError.getTokenError(10050));
        assertEquals(ReservationError.TOKEN_INVALID, ReservationError.getTokenError(10051));
        assertEquals(ReservationError.TOKEN_INVALID, ReservationError.getTokenError(10105));
        assertEquals(ReservationError.TOKEN_INVALID, ReservationError.getTokenError(null));
        assertEquals(HttpStatus.UNAUTHORIZED, ReservationError.TOKEN_MISSING.status);
        assertEquals(HttpStatus.UNAUTHORIZED, ReservationError.TOKEN_INVALID.status);
    }

    @Test
    void shouldAnswerTheOtherRejectionsWithBadRequestExceptPartnerConfigurationError() {
        assertEquals(HttpStatus.BAD_REQUEST, ReservationError.SEAT_RESERVED.status);
        assertEquals(HttpStatus.BAD_REQUEST, ReservationError.UNKNOWN_ERROR.status);
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, ReservationError.PARTNER_UNAUTHORIZED.status);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ReservationError.PARTNER_NOT_AVAILABLE.status);
    }
}
