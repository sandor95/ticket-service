package hu.otp.ticket.service.ticket.api.reservation;

import java.util.List;
import java.util.Optional;

import hu.otp.ticket.service.partner.client.PartnerClient;
import hu.otp.ticket.service.partner.client.model.*;
import hu.otp.ticket.service.ticket.api.common.PartnerErrorMapper;
import hu.otp.ticket.service.ticket.api.partnerquery.EventConverter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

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
        EventDataDTO response = partnerErrorMapper.call(partnerClient::getEvents);
        Optional<List<EventDTO>> result = Optional.empty();
        if (response != null && Boolean.TRUE.equals(response.getSuccess())) {
            result = Optional.ofNullable(eventConverter.convertToInternalDTO(response));
        }
        log.debug("All events query was successful!");
        return result;
    }

    public Optional<EventDetailsDTO> getEvent(Long eventId) {
        log.debug("Querying Partner for event details, ID: {}...", eventId);
        EventDetailsDataDTO response = partnerErrorMapper.call(() -> partnerClient.getEvent(eventId));
        Optional<EventDetailsDTO> result = Optional.empty();
        if (response != null && Boolean.TRUE.equals(response.getSuccess())) {
            result = Optional.ofNullable(eventConverter.convertToInternalDTO(response));
        }
        log.debug("Event query was successful!");
        return result;
    }
}
