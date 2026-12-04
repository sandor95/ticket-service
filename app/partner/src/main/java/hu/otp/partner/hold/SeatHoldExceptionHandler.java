package hu.otp.partner.hold;

import hu.otp.partner.exception.PartnerErrorDTO;
import hu.otp.partner.reservation.exception.ReservationError;
import hu.otp.partner.reservation.exception.ReservationException;
import hu.otp.ticket.service.model.ErrorMessage;
import hu.otp.ticket.service.util.Util;
import jakarta.annotation.Priority;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Slf4j
// NOTE: a lower value wins; this advice must answer before the generic advice (priority 5) of the partner package
@Priority(1)
@RestControllerAdvice(basePackages = "hu.otp.partner.hold")
public class SeatHoldExceptionHandler {

    @ExceptionHandler(ReservationException.class)
    public ResponseEntity<PartnerErrorDTO> handleReservationException(ReservationException exception) {
        ReservationError error = exception.getReservationError();
        log.warn("Seat operation rejected: {}", exception.getMessage());
        return ResponseEntity.status(error.httpStatus).body(new PartnerErrorDTO(false, error.errorCode));
    }

    @ExceptionHandler({InvalidSeatRequestException.class, MissingRequestHeaderException.class})
    public ResponseEntity<ErrorMessage> handleInvalidRequest(Exception exception) {
        String errorId = Util.randomUuid();
        log.warn("Seat operation request is not valid! Error ID: {}, cause: {}", errorId, exception.getMessage());
        ErrorMessage body = ErrorMessage.builder().message("Request not processable!").id(errorId).build();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }
}
