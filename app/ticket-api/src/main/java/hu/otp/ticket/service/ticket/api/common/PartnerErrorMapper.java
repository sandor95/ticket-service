package hu.otp.ticket.service.ticket.api.common;

import static hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError.PARTNER_UNAUTHORIZED;
import static hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError.UNKNOWN_ERROR;

import hu.otp.ticket.service.ticket.api.exception.PartnerRejectedException;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;

@Component
public class PartnerErrorMapper {

    /**
     * Maps a 4xx answer of the partner to a ticket-api error: 401 is a configuration error of the API key,
     * the partner error codes map through {@link ReservationError#getErrorFromPartnerError(Integer)}.
     * An answer without a known error code stays as it is and ends as a server error.
     */
    public RuntimeException translate(HttpClientErrorException exception) {
        if (exception.getStatusCode().isSameCodeAs(HttpStatus.UNAUTHORIZED)) {
            return new PartnerRejectedException(PARTNER_UNAUTHORIZED);
        }
        ReservationError error = ReservationError.getErrorFromPartnerError(RemoteErrorCode.read(exception));
        return error == UNKNOWN_ERROR ? exception : new PartnerRejectedException(error);
    }
}
