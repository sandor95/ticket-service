package hu.otp.ticket.service.ticket.api.reservation.model;

// NOTE: plan section 3.3: a remote answer is a success, a definite rejection with its code, or unknown
public record RemoteOutcome<T>(Kind kind, T value, Integer errorCode) {

    public enum Kind {
        SUCCESS,
        REJECTED,
        UNKNOWN
    }

    public static <T> RemoteOutcome<T> success(T value) {
        return new RemoteOutcome<>(Kind.SUCCESS, value, null);
    }

    public static <T> RemoteOutcome<T> rejected(Integer errorCode) {
        return new RemoteOutcome<>(Kind.REJECTED, null, errorCode);
    }

    public static <T> RemoteOutcome<T> unknown() {
        return new RemoteOutcome<>(Kind.UNKNOWN, null, null);
    }
}
