package hu.otp.ticket.service.ticket.api.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.nio.charset.StandardCharsets;

import hu.otp.ticket.service.ticket.api.exception.PartnerRejectedException;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

class PartnerErrorMapperTest {

    private final PartnerErrorMapper mapper = new PartnerErrorMapper();

    @ParameterizedTest
    @CsvSource({"404,90001,EVENT_NOT_EXISTS", "422,90001,EVENT_NOT_EXISTS", "422,90002,SEAT_NOT_EXISTS",
        "422,90010,SEAT_RESERVED", "422,90090,EVENT_STARTED"})
    void shouldMapThePartnerErrorCode(int status, int partnerCode, ReservationError expected) {
        HttpClientErrorException partnerError = partnerError(status, "{\"success\":false,\"errorCode\":" + partnerCode + "}");

        RuntimeException result = mapper.translate(partnerError);

        PartnerRejectedException rejected = assertInstanceOf(PartnerRejectedException.class, result);
        assertEquals(expected, rejected.getError());
    }

    @Test
    void shouldMapUnauthorizedToPartnerConfigurationError() {
        HttpClientErrorException partnerError = partnerError(401, "{\"success\":false,\"errorCode\":90401}");

        RuntimeException result = mapper.translate(partnerError);

        PartnerRejectedException rejected = assertInstanceOf(PartnerRejectedException.class, result);
        assertEquals(ReservationError.PARTNER_UNAUTHORIZED, rejected.getError());
        assertEquals(20999, rejected.getError().errorCode);
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, rejected.getError().status);
    }

    @ParameterizedTest
    @CsvSource({"400,'{\"errorCode\":12345}'", "400,'not json'", "404,''"})
    void shouldKeepTheOriginalExceptionWhenTheErrorCodeIsUnknown(int status, String body) {
        HttpClientErrorException partnerError = partnerError(status, body);

        assertSame(partnerError, mapper.translate(partnerError));
    }

    private static HttpClientErrorException partnerError(int status, String body) {
        HttpStatus httpStatus = HttpStatus.valueOf(status);
        return HttpClientErrorException.create(httpStatus, httpStatus.getReasonPhrase(), new HttpHeaders(),
                                               body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }
}
