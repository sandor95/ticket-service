package hu.otp.ticket.service.ticket.api.persistentlayer;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

public final class UniqueKeys {

    public static final String EVENT_SEAT = "UQ_EVENT_SEAT";

    public static final String EVENT_USER = "UQ_EVENT_USER";

    UniqueKeys() {
        throw new UnsupportedOperationException("Cannot initialize utility class");
    }

    // NOTE: T-18. MySQL names the key "TABLE.KEY" in its duplicate-entry message, and Hibernate passes that name on
    public static boolean isViolated(DataIntegrityViolationException exception, String key) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                String name = violation.getConstraintName();
                return key.equals(name) || name != null && name.endsWith("." + key);
            }
        }
        return false;
    }
}
