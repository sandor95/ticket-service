package hu.otp.ticket.service.util;

import static hu.otp.ticket.service.Const.BUDAPEST_ZONE_ID;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;

public class Util {

    Util() {
        throw new UnsupportedOperationException("Cannot initialize utility class");
    }

    public static String randomUuid() {
        return UUID.randomUUID().toString();
    }

    public static ZonedDateTime sysdate() {
        return ZonedDateTime.now();
    }

    public static ZonedDateTime parseFromUtc(@NotNull Long timeInSeconds) {
        Instant instant = Instant.ofEpochMilli(timeInSeconds);
        return ZonedDateTime.ofInstant(instant, BUDAPEST_ZONE_ID);
    }
}