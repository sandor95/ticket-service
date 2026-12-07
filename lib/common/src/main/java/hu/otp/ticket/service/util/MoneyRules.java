package hu.otp.ticket.service.util;

import java.math.BigDecimal;

import hu.otp.ticket.service.model.Currency;

// NOTE: ADR-0012. No rounding exists here: a future computation on amounts chooses its RoundingMode explicitly.
public final class MoneyRules {

    static final int MAX_INTEGER_DIGITS = 13;

    MoneyRules() {
        throw new UnsupportedOperationException("Cannot initialize utility class");
    }

    public static boolean isValidAmount(BigDecimal amount, Currency currency) {
        if (amount == null || currency == null || amount.signum() <= 0) {
            return false;
        }
        BigDecimal stripped = amount.stripTrailingZeros();
        int fractionDigits = Math.max(stripped.scale(), 0);
        int integerDigits = stripped.precision() - stripped.scale();
        return fractionDigits <= fractionDigits(currency) && integerDigits <= MAX_INTEGER_DIGITS;
    }

    public static BigDecimal normalize(BigDecimal amount) {
        if (amount == null) {
            return null;
        }
        BigDecimal stripped = amount.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }

    private static int fractionDigits(Currency currency) {
        return java.util.Currency.getInstance(currency.name()).getDefaultFractionDigits();
    }
}
