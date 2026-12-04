package hu.otp.ticket.service.system;

import java.time.Duration;
import java.time.Instant;
import java.util.function.BooleanSupplier;

final class Waits {

    private static final Duration POLL = Duration.ofMillis(100);

    private Waits() {
    }

    static void until(String description, Duration timeout, BooleanSupplier condition) {
        Instant deadline = Instant.now().plus(timeout);
        while (!condition.getAsBoolean()) {
            if (Instant.now().isAfter(deadline)) {
                throw new AssertionError("Timed out after " + timeout + " waiting for " + description);
            }
            pause(POLL);
        }
    }

    static void pause(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting", ex);
        }
    }
}
