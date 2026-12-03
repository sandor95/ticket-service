package hu.otp.ticket.service.ticket.api.reservation.exception;

import lombok.Getter;

@Getter
public class ReservationConflictException extends RuntimeException {

    private final String transactionId;

    public ReservationConflictException(String transactionId) {
        super("Reservation " + transactionId + " was changed by another writer");
        this.transactionId = transactionId;
    }
}
