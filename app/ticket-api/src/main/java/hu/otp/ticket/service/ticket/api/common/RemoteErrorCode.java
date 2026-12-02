package hu.otp.ticket.service.ticket.api.common;

import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reads the {@code errorCode} field of the JSON body of an error response of partner or core-api. */
public final class RemoteErrorCode {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private RemoteErrorCode() {
    }

    /** The error code, null when the body is empty, not JSON or has no integer errorCode. */
    public static Integer read(RestClientResponseException exception) {
        try {
            JsonNode errorCode = MAPPER.readTree(exception.getResponseBodyAsString()).path("errorCode");
            return errorCode.isInt() ? errorCode.intValue() : null;
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
