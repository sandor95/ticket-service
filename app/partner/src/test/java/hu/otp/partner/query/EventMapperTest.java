package hu.otp.partner.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import org.junit.jupiter.api.Test;

class EventMapperTest {

    final EventMapper mapper = new EventMapperImpl();

    @Test
    void shouldConvertToEpochMillisWhateverTheZone() {
        ZonedDateTime utc = ZonedDateTime.of(2026, 12, 7, 10, 0, 0, 0, ZoneOffset.UTC);
        long expected = utc.toInstant().toEpochMilli();

        assertEquals(expected, mapper.toEpochMilli(utc));
        assertEquals(expected, mapper.toEpochMilli(utc.withZoneSameInstant(ZoneId.of("Europe/Budapest"))));
    }

    @Test
    void shouldFailOnMissingTimeLikeTheHandwrittenConverter() {
        assertThrows(NullPointerException.class, () -> mapper.toEpochMilli(null));
    }
}
