package hu.otp.ticket.service.main.api.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public class TokenValidationException extends Exception {

    private static final Integer INVALID_TOKEN = 10051;

    private final Integer errorCode;

    public static TokenValidationException invalidToken() {
        return new TokenValidationException(INVALID_TOKEN);
    }

    @Override
    public String getMessage() {
        return "Error code: [" + errorCode + "]";
    }
}