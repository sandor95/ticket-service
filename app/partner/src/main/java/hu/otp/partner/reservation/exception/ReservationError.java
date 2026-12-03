package hu.otp.partner.reservation.exception;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@RequiredArgsConstructor
public enum ReservationError {

    INVALID_EVENT_ID(90001, HttpStatus.UNPROCESSABLE_ENTITY),
    INVALID_SEAT_ID(90002, HttpStatus.UNPROCESSABLE_ENTITY),
    SEAT_RESERVED(90010, HttpStatus.UNPROCESSABLE_ENTITY),
    SOLD_SEAT_NOT_CANCELLABLE(90011, HttpStatus.CONFLICT),
    EVENT_ALREADY_FINISHED(90090, HttpStatus.UNPROCESSABLE_ENTITY);

    public final Integer errorCode;

    public final HttpStatus httpStatus;

}
