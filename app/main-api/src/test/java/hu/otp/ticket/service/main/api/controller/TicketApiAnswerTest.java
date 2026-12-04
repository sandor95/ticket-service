package hu.otp.ticket.service.main.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TicketApiAnswerTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "{\"errorCode\":20404}|true",
        "{\"errorCode\":null}|false",
        "{\"errorCode\":\"20404\"}|false",
        "{\"message\":\"Error\"}|false",
        "<html>crash</html>|false",
        "''|false"
    })
    void shouldAcceptOnlyBodyWithNumericErrorCode(String body, boolean expected) {
        assertEquals(expected, TicketApiAnswer.hasErrorCode(body));
    }
}
