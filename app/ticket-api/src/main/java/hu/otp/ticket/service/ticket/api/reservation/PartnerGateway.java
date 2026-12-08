package hu.otp.ticket.service.ticket.api.reservation;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import hu.otp.ticket.service.partner.client.PartnerClient;
import hu.otp.ticket.service.partner.client.model.*;
import hu.otp.ticket.service.ticket.api.common.PartnerErrorMapper;
import hu.otp.ticket.service.ticket.api.exception.PartnerRejectedException;
import hu.otp.ticket.service.ticket.api.partnerquery.EventConverter;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;

@Slf4j
@RequiredArgsConstructor
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Component
public class PartnerGateway {

    private final PartnerClient partnerClient;

    private final EventConverter eventConverter;

    private final PartnerErrorMapper partnerErrorMapper;

    public Optional<List<EventDTO>> getAllEvents() {
        log.debug("Querying Partner for events...");
        EventDataDTO response = call(partnerClient::getEvents);
        Optional<List<EventDTO>> result = Optional.empty();
        if (response != null && Boolean.TRUE.equals(response.getSuccess())) {
            result = Optional.ofNullable(eventConverter.convertToInternalDTO(response));
        }
        log.debug("All events query was successful!");
        return result;
    }

    public Optional<EventDetailsDTO> getEvent(Long eventId) {
        log.debug("Querying Partner for event details, ID: {}...", eventId);
        EventDetailsDataDTO response = call(() -> partnerClient.getEvent(eventId));
        Optional<EventDetailsDTO> result = Optional.empty();
        if (response != null && Boolean.TRUE.equals(response.getSuccess())) {
            result = Optional.ofNullable(eventConverter.convertToInternalDTO(response));
        }
        log.debug("Event query was successful!");
        return result;
    }

    // NOTE: T-17: an answer that is neither a result nor a known partner rejection (an unreadable body, a 4xx without
    // a known error code) is answered as "partner not available" before anything is stored
    private <T> T call(Supplier<T> partnerCall) {
        try {
            return partnerErrorMapper.call(partnerCall);
        } catch (RestClientException ex) {
            log.warn("Unexpected partner answer in the pre-check: {}", ex.getMessage());
            throw new PartnerRejectedException(ReservationError.PARTNER_NOT_AVAILABLE);
        }
    }
}
