package hu.otp.ticket.service.system;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

// NOTE: scenario time: T0 is the start of the scenario, one scenario minute is Timing.MINUTE
final class Timeline {

    private final Instant start = Instant.now();

    void at(double minutes) {
        Duration left = Duration.between(Instant.now(), start.plus(Timing.minutes(minutes)));
        if (!left.isNegative()) {
            Waits.pause(left);
        }
    }

    static <T> CompletableFuture<T> meanwhile(Supplier<T> call) {
        return CompletableFuture.supplyAsync(call);
    }
}
