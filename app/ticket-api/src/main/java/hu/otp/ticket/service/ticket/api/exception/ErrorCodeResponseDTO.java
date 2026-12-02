package hu.otp.ticket.service.ticket.api.exception;

/** Error body of the endpoints that have no response DTO of their own. */
public record ErrorCodeResponseDTO(boolean success, Integer errorCode) {
}
