package hu.otp.partner.hold.model;

public record TicketStatusDTO(TicketStatus status, Long holdExpiresAt, Long reservationId) {

    public static TicketStatusDTO held(Long holdExpiresAt) {
        return new TicketStatusDTO(TicketStatus.HELD, holdExpiresAt, null);
    }

    public static TicketStatusDTO sold(Long reservationId) {
        return new TicketStatusDTO(TicketStatus.SOLD, null, reservationId);
    }

    public static TicketStatusDTO of(TicketStatus status) {
        return new TicketStatusDTO(status, null, null);
    }
}
