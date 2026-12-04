package hu.otp.ticket.service.ticket.api.exception;

public class CoreUnavailableException extends RuntimeException {

    public CoreUnavailableException() {
        super("core-api did not give a usable token check answer");
    }
}
