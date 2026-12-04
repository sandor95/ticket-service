package hu.otp.ticket.service.ticket.api.model;

import static hu.otp.ticket.service.ticket.api.model.ReservationStatus.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ReservationStatusTest {

    // NOTE: plan section 10.4
    private static final Map<ReservationStatus, Set<ReservationStatus>> PLAN = Map.of(
            PENDING, Set.of(HELD, FAILED, CANCELLING),
            HELD, Set.of(PAID, CANCELLING),
            PAID, Set.of(CONFIRMED, REFUND_PENDING),
            CANCELLING, Set.of(CANCELLED),
            REFUND_PENDING, Set.of(REFUNDED));

    static Stream<Arguments> everyPair() {
        return EnumSet.allOf(ReservationStatus.class).stream()
                      .flatMap(source -> EnumSet.allOf(ReservationStatus.class).stream()
                                                .map(target -> Arguments.of(source, target)));
    }

    @ParameterizedTest
    @MethodSource("everyPair")
    void shouldAllowExactlyThePlannedTransitions(ReservationStatus source, ReservationStatus target) {
        boolean planned = PLAN.getOrDefault(source, Set.of()).contains(target);

        assertEquals(planned, source.canMoveTo(target), source + " -> " + target);
    }

    @Test
    void shouldDeleteTheReservationOnlyForTerminalFailures() {
        Set<ReservationStatus> deleting = EnumSet.noneOf(ReservationStatus.class);
        for (ReservationStatus status : ReservationStatus.values()) {
            if (status.deletesReservation()) {
                deleting.add(status);
            }
        }

        assertEquals(Set.of(FAILED, CANCELLED, REFUNDED), deleting);
    }
}
