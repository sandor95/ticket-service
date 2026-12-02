package hu.otp.ticket.service.ticket.api.exception;

import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public class InvalidUserException extends RuntimeException {

    /** TOKEN_MISSING or TOKEN_INVALID. */
    private final ReservationError error;
}
