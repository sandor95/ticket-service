package hu.otp.ticket.service.coreapi.client;

import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

// NOTE: the client contract tests match amounts with equalToJson; a decimal amount must match the whole number of a
// contract file however many trailing zeros it is written with (T-29, spike a)
class JsonNumberMatchingTest {

    private static final String CONTRACT_BODY = "{\"amount\":1000}";

    @ParameterizedTest
    @ValueSource(strings = {"1000", "1000.0", "1000.00", "1000.0000"})
    void shouldMatchWholeAmountWhenItIsWrittenWithTrailingZeros(String amount) {
        assertTrue(equalToJson(CONTRACT_BODY).match("{\"amount\":" + amount + "}").isExactMatch());
    }

    @Test
    void shouldNotMatchWhenTheAmountHasFraction() {
        assertFalse(equalToJson(CONTRACT_BODY).match("{\"amount\":1000.5}").isExactMatch());
    }
}
