package hu.otp.ticket.service.ticket.api.exception;

import hu.otp.ticket.service.exception.BaseExceptionHandler;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.annotation.Priority;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Slf4j
@Priority(5)
@RestControllerAdvice(basePackages = "hu.otp.ticket.service.ticket.api")
public class TicketApiExceptionHandler extends BaseExceptionHandler {

    @ExceptionHandler(InvalidUserException.class)
    @ApiResponse(responseCode = "401", description = "Invalid user, error code 10050 or 10051")
    public ResponseEntity<ErrorCodeResponseDTO> handleInvalidUserException(InvalidUserException exception) {
        log.warn("Unsuccessful user token validation, error code: {}", exception.getError().errorCode);
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(buildBody(exception.getError()));
    }

    @ExceptionHandler(PartnerRejectedException.class)
    @ApiResponse(responseCode = "404", description = "The event does not exist, error code 20001")
    @ApiResponse(responseCode = "503", description = "Partner is not available, error code 20404")
    public ResponseEntity<ErrorCodeResponseDTO> handlePartnerRejectedException(PartnerRejectedException exception) {
        ReservationError error = exception.getError();
        log.warn("Partner rejected the query, error code: {}", error.errorCode);
        HttpStatus status = error == ReservationError.EVENT_NOT_EXISTS ? HttpStatus.NOT_FOUND : error.status;
        return ResponseEntity.status(status).body(buildBody(error));
    }

    private static ErrorCodeResponseDTO buildBody(ReservationError error) {
        return new ErrorCodeResponseDTO(false, error.errorCode);
    }

}
