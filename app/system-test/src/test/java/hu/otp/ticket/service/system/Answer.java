package hu.otp.ticket.service.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpHeaders;

import tools.jackson.databind.JsonNode;

record Answer(int status, JsonNode body, HttpHeaders headers) {

    String header(String name) {
        return headers.firstValue(name).orElse(null);
    }

    String transactionId() {
        return text("transactionId");
    }

    Integer errorCode() {
        JsonNode code = body.get("errorCode");
        return code == null || code.isNull() ? null : code.asInt();
    }

    Answer assertSuccess() {
        assertEquals(200, status, this::toString);
        assertTrue(body.get("success").asBoolean(), this::toString);
        return this;
    }

    Answer assertPending() {
        return assertError(202, 20999);
    }

    Answer assertError(int expectedStatus, int expectedCode) {
        assertEquals(expectedStatus, status, this::toString);
        assertEquals(expectedCode, errorCode(), this::toString);
        JsonNode success = body.get("success");
        assertFalse(success != null && success.asBoolean(), this::toString);
        return this;
    }

    String text(String field) {
        JsonNode value = body.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }
}
