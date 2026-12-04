package hu.otp.partner.persistentlayer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

@ExtendWith(MockitoExtension.class)
class DatabaseClockTest {

    @Mock
    JdbcTemplate jdbcTemplate;

    @InjectMocks
    DatabaseClock clock;

    @Test
    void shouldReadTheDatabaseTimeInEpochSeconds() {
        // given
        when(jdbcTemplate.queryForObject("SELECT UNIX_TIMESTAMP()", Long.class)).thenReturn(1_796_292_000L);

        // when
        Instant now = clock.now();

        // then
        assertEquals(Instant.ofEpochSecond(1_796_292_000L), now);
    }
}
