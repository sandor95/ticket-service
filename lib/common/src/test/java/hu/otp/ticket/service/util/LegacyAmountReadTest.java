package hu.otp.ticket.service.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

// NOTE: documents why the integer-only CHECK constraints gate fractional amounts: a service of the previous version
// still reads a price or an amount into an Integer or Long field (T-29, spike c)
class LegacyAmountReadTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    void shouldReadWholeDecimalPriceIntoLegacyIntegerField() {
        assertEquals(4590, MAPPER.readValue("{\"price\":4590.0000}", LegacySeat.class).price());
    }

    @Test
    void shouldTruncateFractionalPriceInLegacyIntegerField() {
        assertEquals(4590, MAPPER.readValue("{\"price\":4590.5}", LegacySeat.class).price());
    }

    @Test
    void shouldTruncateFractionalAmountInLegacyLongField() {
        assertEquals(1000L, MAPPER.readValue("{\"amount\":1000.5}", LegacyPayment.class).amount());
    }

    record LegacySeat(Integer price) {
    }

    record LegacyPayment(Long amount) {
    }
}
