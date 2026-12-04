package hu.otp.ticket.service.ticket.api.persistentlayer;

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

    private static final long SECONDS = 1_796_299_200L;

    @Mock
    private JdbcTemplate jdbcTemplate;

    @InjectMocks
    private DatabaseClock clock;

    @Test
    void shouldReadTheTimeOfTheDatabase() {
        when(jdbcTemplate.queryForObject("SELECT UNIX_TIMESTAMP()", Long.class)).thenReturn(SECONDS);

        assertEquals(Instant.ofEpochSecond(SECONDS), clock.now());
    }
}
