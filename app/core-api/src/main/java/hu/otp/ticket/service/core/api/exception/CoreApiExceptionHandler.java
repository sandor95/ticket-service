package hu.otp.ticket.service.core.api.exception;

import static hu.otp.ticket.service.core.api.CoreApiApplication.APP_NAME;

import hu.otp.ticket.service.core.api.payment.exception.PaymentException;
import hu.otp.ticket.service.core.api.payment.exception.PaymentStatusConflictException;
import hu.otp.ticket.service.core.api.payment.model.PaymentResponseDTO;
import hu.otp.ticket.service.core.api.payment.model.PaymentStatusDTO;
import hu.otp.ticket.service.exception.BaseExceptionHandler;
import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalType;
import hu.otp.ticket.service.util.Util;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.annotation.Priority;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RequiredArgsConstructor
@Slf4j
@Priority(5)
@RestControllerAdvice(basePackages = "hu.otp.ticket.service.core.api")
public class CoreApiExceptionHandler extends BaseExceptionHandler {

    private final JournalService journalService;

    @ExceptionHandler(PaymentException.class)
    @ApiResponse(responseCode = "400", description = "Payment was rejected, details in response body",
            content = {@Content(mediaType = "application/json", schema = @Schema(implementation = PaymentResponseDTO.class))})
    public ResponseEntity<PaymentResponseDTO> handleUnhandledException(PaymentException exception) {
        log.error("{} payment transaction has been rejected due {}",
                exception.getPaymentTransactionId(), exception.getPaymentError(), exception);
        PaymentResponseDTO responseDTO = PaymentResponseDTO.builder()
                                                            .errorCode(exception.getPaymentError().errorCode)
                                                            .paymentTransactionId(exception.getPaymentTransactionId())
                                                            .success(false)
                                                            .build();
        saveJournal(responseDTO, exception);
        return ResponseEntity.status(exception.getPaymentError().httpStatus).body(responseDTO);
    }

    @ExceptionHandler(PaymentStatusConflictException.class)
    @ApiResponse(responseCode = "409", description = "The payment transaction is in a conflicting status",
            content = {@Content(mediaType = "application/json", schema = @Schema(implementation = PaymentStatusDTO.class))})
    public ResponseEntity<PaymentStatusDTO> handleStatusConflict(PaymentStatusConflictException exception) {
        log.warn("Payment status conflict: {}", exception.getStatus());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(exception.getStatus());
    }

    @ExceptionHandler(TokenException.class)
    @ApiResponse(responseCode = "401", description = "User token is missing, expired or invalid",
            content = {@Content(mediaType = "application/json", schema = @Schema(implementation = PaymentResponseDTO.class))})
    public ResponseEntity<PaymentResponseDTO> handleTokenException(TokenException exception) {
        log.warn("Request has been rejected due token error: {}", exception.getTokenError());
        PaymentResponseDTO responseDTO = PaymentResponseDTO.builder()
                                                            .errorCode(exception.getTokenError().errorCode)
                                                            .success(false)
                                                            .build();
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(responseDTO);
    }

    private void saveJournal(PaymentResponseDTO paymentResponseDTO, PaymentException exception) {
        Journal journal = Journal.builder()
                                .application(APP_NAME)
                                .type(JournalType.PAYMENT)
                                .timestamp(Util.sysdate())
                                .content(createJournalContent(paymentResponseDTO, exception))
                                .build();
        journalService.save(journal);
    }

    private String createJournalContent(PaymentResponseDTO paymentResponseDTO, PaymentException exception) {
        return "Exception occurred during payment transaction: [" + exception.getPaymentTransactionId() + "]\n"
                + "Payment error: " + exception.getPaymentError().name() + "\n"
                + "Response: " + paymentResponseDTO;
    }
}