package hu.otp.ticket.service.system;

import java.time.Duration;

// NOTE: the services run with the scenario profile (application-scenario.yml of each service): one scenario minute is
// one second. These values mirror that profile for the waits of the tests
final class Timing {

    static final Duration MINUTE = Duration.ofSeconds(1);

    // NOTE: reconciler.min-age of the ticket-api scenario profile
    static final Duration MIN_AGE = Duration.ofSeconds(5);

    // NOTE: 2 s longer than any read timeout of the scenario profile (3 s), so the stopped answer counts as lost
    static final Duration LOST = Duration.ofSeconds(5);

    // NOTE: shorter than the read timeout: a slow but successful call
    static final Duration SLOW = Duration.ofMillis(800);

    // NOTE: 1 s shorter than the read timeout: a call slow enough for the test to change data while it runs
    static final Duration SLOWER = Duration.ofSeconds(2);

    private Timing() {
    }

    static Duration minutes(double count) {
        return Duration.ofMillis(Math.round(MINUTE.toMillis() * count));
    }
}
