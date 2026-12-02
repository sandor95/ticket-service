package hu.otp.ticket.service.main.api.exception;

import static hu.otp.ticket.service.main.api.MainApiApplication.APP_NAME;

import hu.otp.ticket.service.exception.BaseExceptionHandler;
import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalType;
import hu.otp.ticket.service.model.ErrorMessage;
import hu.otp.ticket.service.util.Util;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.annotation.Priority;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.RestClientResponseException;

@RequiredArgsConstructor(onConstructor = @__(@Autowired))
@Slf4j
@Priority(5)
@RestControllerAdvice(basePackages = "hu.otp.ticket.service")
public class MainApiExceptionHandler extends BaseExceptionHandler {

    private static final Integer TOKEN_MISSING = 10050;

    private static final Integer TOKEN_INVALID = 10051;

    private final JournalService journalService;

    @ExceptionHandler(Exception.class)
    @ApiResponse(responseCode = "500", description = "Error occurred",
            content = {@Content(mediaType = "application/json", schema = @Schema(implementation = ErrorMessage.class))})
    public ResponseEntity<ErrorMessage> handleUnhandledException(Exception exception) {
        log.error("Unhandled exception", exception);
        String uuid = Util.randomUuid();
        ErrorMessage errorMessage = ErrorMessage.builder().id(uuid).message("Error").build();
        saveJournal(errorMessage.toString(), exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorMessage);
    }

    @ExceptionHandler(RestClientResponseException.class)
    @ApiResponse(responseCode = "default", description = "Error response of ticket-api or core-api, passed through unchanged")
    public ResponseEntity<String> handleDownstreamError(RestClientResponseException exception) {
        log.warn("Downstream service answered with error status: {}", exception.getStatusCode());
        String body = exception.getResponseBodyAsString();
        saveJournal(exception.getStatusCode() + ": " + body, exception);
        return ResponseEntity.status(exception.getStatusCode())
                             .contentType(MediaType.APPLICATION_JSON)
                             .body(body);
    }

    @ExceptionHandler(TokenValidationException.class)
    @ApiResponse(responseCode = "401", description = "Invalid user credentials, error code 10050 or 10051",
                    content = {@Content(mediaType = "application/json",
                                        schema = @Schema(implementation = ErrorCodeResponseDTO.class))})
    public ResponseEntity<ErrorCodeResponseDTO> handleTokenValidationException(TokenValidationException exception) {
        log.warn("Token validation failed!", exception);
        Integer errorCode = TOKEN_MISSING.equals(exception.getErrorCode()) ? TOKEN_MISSING : TOKEN_INVALID;
        ErrorCodeResponseDTO body = new ErrorCodeResponseDTO(false, errorCode);
        saveJournal(body.toString(), exception);
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(body);
    }

    private void saveJournal(String response, Exception exception) {
        Journal journal = Journal.builder()
                .application(APP_NAME)
                .type(JournalType.TOKEN_VALIDATION)
                .timestamp(Util.sysdate())
                .content(createJournalContent(response, exception))
                .build();
        journalService.save(journal);
    }

    private String createJournalContent(String response, Exception exception) {
        return "Exception occurred: " + exception.getMessage() + "]\nResponse: " + response;
    }
}
