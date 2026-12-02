package hu.otp.ticket.service.ticket.api.common;

import static hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError.PARTNER_NOT_AVAILABLE;
import static hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError.PARTNER_UNAUTHORIZED;
import static hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError.UNKNOWN_ERROR;

import java.util.function.Supplier;

import hu.otp.ticket.service.ticket.api.exception.PartnerRejectedException;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

@Slf4j
@Component
public class PartnerErrorMapper {

    public <T> T call(Supplier<T> partnerCall) {
        try {
            return partnerCall.get();
        } catch (HttpClientErrorException ex) {
            throw translate(ex);
        } catch (HttpServerErrorException | ResourceAccessException ex) {
            log.warn("Partner is not available: {}", ex.getMessage());
            throw new PartnerRejectedException(PARTNER_NOT_AVAILABLE);
        }
    }

    public RuntimeException translate(HttpClientErrorException exception) {
        if (exception.getStatusCode().isSameCodeAs(HttpStatus.UNAUTHORIZED)) {
            return new PartnerRejectedException(PARTNER_UNAUTHORIZED);
        }
        ReservationError error = ReservationError.getErrorFromPartnerError(RemoteErrorCode.read(exception));
        return error == UNKNOWN_ERROR ? exception : new PartnerRejectedException(error);
    }
}
