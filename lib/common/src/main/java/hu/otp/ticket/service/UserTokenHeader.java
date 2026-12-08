package hu.otp.ticket.service;

import static hu.otp.ticket.service.Const.X_USER_TOKEN;

import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.function.Supplier;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;

// NOTE: ADR-0013: only one header line named exactly "x-user-token" is read; another case counts as missing, several
// lines in any case make the request invalid. The container matches values case-insensitively and lists each name once,
// in the case of its first line, so with one line the listed name is that line's own name.
@Slf4j
public record UserTokenHeader(Status status, String token) {

    private static final UserTokenHeader MISSING = new UserTokenHeader(Status.MISSING, null);

    private static final UserTokenHeader DUPLICATE = new UserTokenHeader(Status.DUPLICATE, null);

    public enum Status { MISSING, PRESENT, DUPLICATE }

    public static UserTokenHeader read(HttpServletRequest request) {
        List<String> values = list(request.getHeaders(X_USER_TOKEN));
        if (values.size() > 1) {
            log.warn("User token header rejected: {} lines", values.size());
            return DUPLICATE;
        }
        if (values.isEmpty()) {
            return MISSING;
        }
        if (!list(request.getHeaderNames()).contains(X_USER_TOKEN)) {
            log.warn("User token header ignored: name not in lower case");
            return MISSING;
        }
        return new UserTokenHeader(Status.PRESENT, values.getFirst());
    }

    public boolean isDuplicate() {
        return status == Status.DUPLICATE;
    }

    public <E extends Exception> String tokenOr(Supplier<E> invalid) throws E {
        if (isDuplicate()) {
            throw invalid.get();
        }
        return token;
    }

    private static List<String> list(Enumeration<String> values) {
        return values == null ? List.of() : Collections.list(values);
    }
}
