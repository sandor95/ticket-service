package hu.otp.ticket.service.main.api.exception;

public record ErrorCodeResponseDTO(boolean success, Integer errorCode) {
}
