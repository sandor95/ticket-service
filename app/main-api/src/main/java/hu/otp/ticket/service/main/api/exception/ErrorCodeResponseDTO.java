package hu.otp.ticket.service.main.api.exception;

/** Error body of a token rejected by main-api itself. */
public record ErrorCodeResponseDTO(boolean success, Integer errorCode) {
}
