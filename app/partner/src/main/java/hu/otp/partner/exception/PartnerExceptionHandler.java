package hu.otp.partner.exception;

import static hu.otp.partner.reservation.exception.ReservationError.INVALID_EVENT_ID;

import hu.otp.ticket.service.exception.BaseExceptionHandler;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.annotation.Priority;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Slf4j
@Priority(5)
@RestControllerAdvice(basePackages = "hu.otp.partner")
public class PartnerExceptionHandler extends BaseExceptionHandler {

    @ExceptionHandler(NoEntityFoundException.class)
    @ApiResponse(responseCode = "404", description = "Event not found")
    public ResponseEntity<PartnerErrorDTO> handleNoEntityFound(NoEntityFoundException exception) {
        log.warn("Requested entity not found: {}", exception.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new PartnerErrorDTO(false, INVALID_EVENT_ID.errorCode));
    }
}
