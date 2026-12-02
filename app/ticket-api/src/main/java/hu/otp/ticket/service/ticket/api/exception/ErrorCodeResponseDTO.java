package hu.otp.ticket.service.ticket.api.exception;

public record ErrorCodeResponseDTO(boolean success, Integer errorCode) {
}
