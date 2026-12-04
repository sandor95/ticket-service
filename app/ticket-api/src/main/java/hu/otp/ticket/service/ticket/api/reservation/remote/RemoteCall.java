package hu.otp.ticket.service.ticket.api.reservation.remote;

import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import hu.otp.ticket.service.ticket.api.common.RemoteErrorCode;
import hu.otp.ticket.service.ticket.api.reservation.model.RemoteOutcome;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Slf4j
public final class RemoteCall {

    // NOTE: an empty code set accepts any error code of that HTTP status as a definite rejection
    public static final Set<Integer> ANY_CODE = Set.of();

    private RemoteCall() {
    }

    // IMPORTANT: Set.of rejects contains(null), so a missing code is checked before the lookup
    // NOTE: anything that is neither the call's own success nor a listed rejection is unknown, including
    // connection errors, timeouts and unparsable bodies (plan section 3.3)
    public static <T> RemoteOutcome<T> classify(String name, Supplier<RemoteOutcome<T>> call,
                                                Map<Integer, Set<Integer>> rejections) {
        try {
            return call.get();
        } catch (RestClientResponseException ex) {
            Integer code = RemoteErrorCode.read(ex);
            Set<Integer> codes = rejections.get(ex.getStatusCode().value());
            if (codes != null && (codes.isEmpty() || code != null && codes.contains(code))) {
                log.info("{} rejected with status {} and code {}", name, ex.getStatusCode().value(), code);
                return RemoteOutcome.rejected(code);
            }
            log.warn("{} answered with status {} and code {}: outcome unknown", name, ex.getStatusCode().value(), code);
            return RemoteOutcome.unknown();
        } catch (RestClientException ex) {
            log.warn("{} failed: outcome unknown", name, ex);
            return RemoteOutcome.unknown();
        }
    }
}
