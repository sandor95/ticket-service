package hu.otp.ticket.service.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import hu.otp.ticket.service.model.Currency;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class MoneyRulesTest {

    @ParameterizedTest
    @ValueSource(strings = {"1", "0.01", "0.5", "1.000", "1000.00", "1E+3", "1999.5000", "9999999999999.99"})
    void shouldAcceptAmountWhenItIsPositiveAndFitsTheCurrencyScale(String amount) {
        assertTrue(MoneyRules.isValidAmount(new BigDecimal(amount), Currency.HUF));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.00", "-1", "-0.01", "0.001", "1000.005", "10000000000000", "1000000000000000"})
    void shouldRejectAmountWhenItIsNotPositiveOrDoesNotFitTheCurrencyScale(String amount) {
        assertFalse(MoneyRules.isValidAmount(new BigDecimal(amount), Currency.HUF));
    }

    @Test
    void shouldRejectAmountWhenAmountIsMissing() {
        assertFalse(MoneyRules.isValidAmount(null, Currency.HUF));
    }

    @Test
    void shouldRejectAmountWhenCurrencyIsMissing() {
        assertFalse(MoneyRules.isValidAmount(BigDecimal.ONE, null));
    }

    @ParameterizedTest
    @CsvSource({"4590.0000,4590", "1E+3,1000", "1999.5000,1999.5", "0.50,0.5", "1000,1000", "0.01,0.01"})
    void shouldWriteAmountWithoutTrailingZerosOrExponentWhenNormalized(String amount, String expected) {
        assertEquals(expected, MoneyRules.normalize(new BigDecimal(amount)).toString());
    }

    @Test
    void shouldKeepMissingAmountWhenNormalized() {
        assertNull(MoneyRules.normalize(null));
    }

    @Test
    void shouldThrowExceptionWhenConstructorCalled() {
        assertThrows(UnsupportedOperationException.class, MoneyRules::new);
    }
}
