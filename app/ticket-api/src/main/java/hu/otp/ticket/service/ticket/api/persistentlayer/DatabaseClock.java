package hu.otp.ticket.service.ticket.api.persistentlayer;

import java.time.Instant;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

// NOTE: every "now" of ticket-api comes from its database clock, never from an instance clock (plan section 1)
@RequiredArgsConstructor
@Component
public class DatabaseClock {

    private final JdbcTemplate jdbcTemplate;

    public Instant now() {
        Long seconds = jdbcTemplate.queryForObject("SELECT UNIX_TIMESTAMP()", Long.class);
        return Instant.ofEpochSecond(seconds);
    }
}
