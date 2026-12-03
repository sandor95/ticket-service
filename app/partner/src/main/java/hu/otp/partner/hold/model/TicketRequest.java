package hu.otp.partner.hold.model;

public record TicketRequest(Long eventId, String seatCode, String caller, String transactionId) {
}
