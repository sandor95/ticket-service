package hu.otp.ticket.service.ticket.api.reservation;

import static hu.otp.ticket.service.Const.BUDAPEST_ZONE_ID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import org.junit.jupiter.api.Test;

class ReservationMapperTest {

    private static final Instant INSTANT = Instant.parse("2026-12-31T19:00:00Z");

    private final ReservationMapper mapper = new ReservationMapperImpl();

    @Test
    void shouldShowInstantInBudapestZone() {
        ZonedDateTime zoned = mapper.toBudapestTime(INSTANT);

        assertEquals(BUDAPEST_ZONE_ID, zoned.getZone());
        assertEquals(20, zoned.getHour());
        assertEquals(INSTANT, zoned.toInstant());
    }

    @Test
    void shouldKeepMissingInstantMissing() {
        assertNull(mapper.toBudapestTime(null));
    }

    @Test
    void shouldConvertZonedTimeToInstantWhateverTheZone() {
        assertEquals(INSTANT, mapper.toInstant(INSTANT.atZone(ZoneOffset.UTC)));
        assertEquals(INSTANT, mapper.toInstant(INSTANT.atZone(BUDAPEST_ZONE_ID)));
    }

    @Test
    void shouldKeepMissingZonedTimeMissing() {
        assertNull(mapper.toInstant(null));
    }
}
