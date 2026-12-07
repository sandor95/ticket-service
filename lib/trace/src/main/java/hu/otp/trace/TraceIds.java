package hu.otp.trace;

import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.MDC;

public final class TraceIds {

    public static final String HEADER = "x-trace-id";

    public static final String MDC_KEY = "traceId";

    private static final Pattern FORMAT = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private TraceIds() {
    }

    // NOTE: only a well-formed candidate is kept, so a caller can never put CR, LF or other control characters
    // into a log line or a response header
    public static String accept(String candidate) {
        return candidate != null && FORMAT.matcher(candidate).matches() ? candidate : newId();
    }

    public static String newId() {
        return UUID.randomUUID().toString();
    }

    public static String current() {
        return MDC.get(MDC_KEY);
    }

    public static Scope open(String id) {
        Scope scope = new Scope(MDC.get(MDC_KEY));
        MDC.put(MDC_KEY, id);
        return scope;
    }

    public static final class Scope implements AutoCloseable {

        private final String previous;

        private Scope(String previous) {
            this.previous = previous;
        }

        @Override
        public void close() {
            if (previous == null) {
                MDC.remove(MDC_KEY);
            } else {
                MDC.put(MDC_KEY, previous);
            }
        }
    }
}
