package hu.otp.ticket.service.ticket.api.common;

import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public final class RemoteErrorCode {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private RemoteErrorCode() {
    }

    public static Integer read(RestClientResponseException exception) {
        try {
            JsonNode errorCode = MAPPER.readTree(exception.getResponseBodyAsString()).path("errorCode");
            return errorCode.isInt() ? errorCode.intValue() : null;
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
