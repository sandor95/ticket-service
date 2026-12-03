package hu.otp.ticket.service.ticket.api.reservation.exception;

import hu.otp.ticket.service.exception.BaseExceptionHandler;
import hu.otp.ticket.service.ticket.api.exception.CoreUnavailableException;
import hu.otp.ticket.service.ticket.api.exception.InvalidUserException;
import hu.otp.ticket.service.ticket.api.reservation.model.ReservationResponseDTO;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.annotation.Priority;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;

@Slf4j
@Priority(3)
@RestControllerAdvice(basePackages = "hu.otp.ticket.service.ticket.api.reservation")
public class ReservationExceptionHandler extends BaseExceptionHandler {

    @ExceptionHandler(value = {ReservationException.class})
    @ApiResponse(responseCode = "202", description = "Outcome pending, error code 20999")
    @ApiResponse(responseCode = "400", description = "Reservation rejected")
    @ApiResponse(responseCode = "409", description = "Purchase in progress (20012) or card payment in progress (10110)")
    @ApiResponse(responseCode = "503", description = "Partner is not available, error code 20404")
    public ResponseEntity<ReservationResponseDTO> handlePaymentException(ReservationException ex, WebRequest request) {
        log.warn("Reservation failed [{}], error code: {}! Request: {}",
                ex.getTransactionId(), ex.getReservationError().errorCode, request, ex);
        ReservationResponseDTO responseDTO = buildFailureResultDTO(ex);
        return new ResponseEntity<>(responseDTO, ex.getReservationError().status);
    }

    @ExceptionHandler(InvalidUserException.class)
    @ApiResponse(responseCode = "401", description = "Invalid user, error code 10050 or 10051")
    public ResponseEntity<ReservationResponseDTO> handleInvalidUserException(InvalidUserException ex) {
        log.warn("Unsuccessful user token validation, error code: {}", ex.getError().errorCode);
        ReservationResponseDTO responseDTO = ReservationResponseDTO.builder()
                                                                 .errorCode(ex.getError().errorCode)
                                                                 .success(false)
                                                                 .build();
        return new ResponseEntity<>(responseDTO, HttpStatus.UNAUTHORIZED);
    }

    @ExceptionHandler(CoreUnavailableException.class)
    @ApiResponse(responseCode = "503", description = "core-api gave no usable token check answer, error code 20999")
    public ResponseEntity<ReservationResponseDTO> handleCoreUnavailableException(CoreUnavailableException ex) {
        log.warn("Reservation stopped before it started: {}", ex.getMessage());
        ReservationResponseDTO responseDTO = ReservationResponseDTO.builder()
                                                                 .errorCode(ReservationError.CORE_NOT_AVAILABLE.errorCode)
                                                                 .success(false)
                                                                 .build();
        return new ResponseEntity<>(responseDTO, ReservationError.CORE_NOT_AVAILABLE.status);
    }

    private ReservationResponseDTO buildFailureResultDTO(ReservationException ex) {
        return ReservationResponseDTO.builder()
                                    .errorCode(ex.getReservationError().errorCode)
                                    .transactionId(ex.getTransactionId())
                                    .success(false)
                                    .build();
    }
}