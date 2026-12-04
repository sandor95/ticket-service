package hu.otp.ticket.service.ticket.api.reservation.remote;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.Set;

import hu.otp.ticket.service.ticket.api.reservation.model.RemoteOutcome;
import hu.otp.ticket.service.ticket.api.reservation.model.RemoteOutcome.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.web.client.ResourceAccessException;

class RemoteCallTest {

    private static final Map<Integer, Set<Integer>> REJECTIONS = Map.of(422, Set.of(90010), 409, RemoteCall.ANY_CODE);

    @Test
    void shouldReturnTheOwnOutcomeOfTheCall() {
        RemoteOutcome<String> outcome = RemoteCall.classify("call", () -> RemoteOutcome.success("ok"), REJECTIONS);

        assertEquals(RemoteOutcome.success("ok"), outcome);
    }

    @ParameterizedTest
    @CsvSource({
        "422, 90010, REJECTED, 90010",
        "409, 90011, REJECTED, 90011",
        "422, 90002, UNKNOWN,",
        "500, 90010, UNKNOWN,"
    })
    void shouldClassifyTheErrorAnswerByStatusAndCode(int status, int code, Kind kind, Integer expectedCode) {
        RemoteOutcome<String> outcome = RemoteCall.classify("call", () -> {
            throw RemoteErrors.error(status, "{\"errorCode\":" + code + "}");
        }, REJECTIONS);

        assertEquals(kind, outcome.kind());
        assertEquals(expectedCode, outcome.errorCode());
    }

    @Test
    void shouldRejectAnyBodyOfStatusWithoutCodeList() {
        RemoteOutcome<String> outcome = RemoteCall.classify("call", () -> {
            throw RemoteErrors.error(409, "");
        }, REJECTIONS);

        assertEquals(RemoteOutcome.rejected(null), outcome);
    }

    @Test
    void shouldTreatErrorWithoutCodeOfListedStatusAsUnknown() {
        RemoteOutcome<String> outcome = RemoteCall.classify("call", () -> {
            throw RemoteErrors.error(422, "<html/>");
        }, REJECTIONS);

        assertEquals(RemoteOutcome.unknown(), outcome);
    }

    @Test
    void shouldTreatTheMissingAnswerAsUnknown() {
        RemoteOutcome<String> outcome = RemoteCall.classify("call", () -> {
            throw new ResourceAccessException("read timed out");
        }, REJECTIONS);

        assertEquals(RemoteOutcome.unknown(), outcome);
    }
}
