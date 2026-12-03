package hu.otp.ticket.service.ticket.api.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

class RemoteErrorCodeTest {

    @Test
    void shouldReadTheErrorCodeFromTheBody() {
        assertEquals(10104, RemoteErrorCode.read(error("{\"success\":false,\"errorCode\":10104,\"other\":1}")));
    }

    @Test
    void shouldReturnNullWhenTheBodyHasNoIntegerErrorCode() {
        assertNull(RemoteErrorCode.read(error("{\"success\":false}")));
        assertNull(RemoteErrorCode.read(error("{\"errorCode\":\"x\"}")));
        assertNull(RemoteErrorCode.read(error("[]")));
    }

    @Test
    void shouldReturnNullWhenTheBodyIsEmptyOrNotJson() {
        assertNull(RemoteErrorCode.read(error("")));
        assertNull(RemoteErrorCode.read(error("<html>")));
    }

    @Test
    void shouldReadThePaymentStatusFromTheBody() {
        assertEquals("PAID", RemoteErrorCode.readStatus(error("{\"status\":\"PAID\",\"errorCode\":10108}")));
    }

    @Test
    void shouldReturnNoStatusWhenTheBodyHasNone() {
        assertNull(RemoteErrorCode.readStatus(error("{\"errorCode\":10109}")));
        assertNull(RemoteErrorCode.readStatus(error("<html>")));
    }

    private static HttpClientErrorException error(String body) {
        return HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "Bad Request", new HttpHeaders(),
                                               body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }
}
