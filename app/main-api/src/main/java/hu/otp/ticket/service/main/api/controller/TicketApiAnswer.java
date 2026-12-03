package hu.otp.ticket.service.main.api.controller;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

// NOTE: an error answer of ticket-api carries a numeric errorCode; a 5xx without one is a crash, not an answer
public final class TicketApiAnswer {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private TicketApiAnswer() {
    }

    public static boolean hasErrorCode(String body) {
        try {
            return MAPPER.readTree(body).path("errorCode").isInt();
        } catch (RuntimeException ex) {
            return false;
        }
    }
}
