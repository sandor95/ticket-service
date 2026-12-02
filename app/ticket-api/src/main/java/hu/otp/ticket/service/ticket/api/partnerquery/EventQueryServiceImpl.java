package hu.otp.ticket.service.ticket.api.partnerquery;

import hu.otp.ticket.service.partner.client.PartnerClient;
import hu.otp.ticket.service.partner.client.model.EventDataDTO;
import hu.otp.ticket.service.partner.client.model.EventDetailsDataDTO;
import hu.otp.ticket.service.ticket.api.common.PartnerErrorMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@RequiredArgsConstructor
@Slf4j
@Service
public class EventQueryServiceImpl implements EventQueryService {

    private final PartnerClient partnerClient;

    private final PartnerErrorMapper partnerErrorMapper;

    @Override
    public EventDataDTO getAllEventsFromPartner() {
        log.debug("Querying Partner for events...");
        EventDataDTO events = partnerErrorMapper.call(partnerClient::getEvents);
        log.debug("All events query was successful!");
        log.trace("All events: {}", events);
        return events;
    }

    @Override
    public EventDetailsDataDTO getEvent(Long eventId) {
        log.debug("Querying Partner for event details... [id: {}]", eventId);
        EventDetailsDataDTO event = partnerErrorMapper.call(() -> partnerClient.getEvent(eventId));
        log.debug("Event detail query was successful! [id: {}]", eventId);
        log.trace("Event details: {}", event);
        return event;
    }
}
