package hu.otp.partner.persistentlayer;

import java.time.Instant;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@RequiredArgsConstructor
@Component
public class DatabaseClock {

    private final JdbcTemplate jdbcTemplate;

    // NOTE: epoch seconds carry no time zone, and whole seconds match the precision of the TIMESTAMP columns
    public Instant now() {
        Long epochSeconds = jdbcTemplate.queryForObject("SELECT UNIX_TIMESTAMP()", Long.class);
        return Instant.ofEpochSecond(epochSeconds);
    }
}
