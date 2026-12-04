package hu.otp.ticket.service.ticket.api.reservation.remote;

import java.nio.charset.StandardCharsets;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClientResponseException;

final class RemoteErrors {

    private RemoteErrors() {
    }

    static RestClientResponseException error(int status, int code) {
        return error(status, "{\"errorCode\":" + code + "}");
    }

    static RestClientResponseException error(int status, String body) {
        return new RestClientResponseException("error", HttpStatusCode.valueOf(status), "error", HttpHeaders.EMPTY,
                                               body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }
}
