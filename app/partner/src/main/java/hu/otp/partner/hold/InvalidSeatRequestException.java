package hu.otp.partner.hold;

public class InvalidSeatRequestException extends RuntimeException {

    public InvalidSeatRequestException(String message) {
        super(message);
    }
}
