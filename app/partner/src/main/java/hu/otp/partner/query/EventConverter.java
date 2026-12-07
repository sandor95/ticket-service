package hu.otp.partner.query;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import hu.otp.partner.common.model.Event;
import hu.otp.partner.common.model.Ticket;
import hu.otp.partner.query.model.*;
import hu.otp.ticket.service.util.MoneyRules;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.stereotype.Component;

@Component
public class EventConverter {

    private static final Pattern SEAT_CODE = Pattern.compile("(\\D*)(\\d+)");

    private static final Comparator<String> SEAT_CODE_ORDER = Comparator.comparing(EventConverter::seatPrefix)
                                                                        .thenComparingLong(EventConverter::seatNumber)
                                                                        .thenComparing(Comparator.naturalOrder());

    public EventDataDTO convertToEventListDTO(List<Event> events) {
        List<EventDTO> eventDTOS;
        if (CollectionUtils.isEmpty(events)) {
            eventDTOS = List.of();
        } else {
            eventDTOS = events.stream()
                    .map(this::convertEventToDTO)
                    .sorted(Comparator.comparing(EventDTO::eventId))
                    .toList();
        }
        return new EventDataDTO(eventDTOS, true);
    }

    public EventDetailsDataDTO convertToEventDetailsListDTO(Event event) {
        EventDetailsDTO data = event != null ? convertEventToDetailsDTO(event) : null;
        return new EventDetailsDataDTO(data, true);
    }

    private EventDetailsDTO convertEventToDetailsDTO(Event event) {
        return EventDetailsDTO.builder()
                            .eventId(event.getId())
                            .seats(extractSeats(event))
                            .build();
    }

    private Collection<SeatDTO> extractSeats(Event event) {
        return event.getTickets().stream()
                                .map(this::extractSeat)
                                .sorted(Comparator.comparing(SeatDTO::id, SEAT_CODE_ORDER))
                                .toList();
    }

    private static String seatPrefix(String seatCode) {
        Matcher matcher = SEAT_CODE.matcher(seatCode);
        return matcher.matches() ? matcher.group(1) : seatCode;
    }

    private static long seatNumber(String seatCode) {
        Matcher matcher = SEAT_CODE.matcher(seatCode);
        return matcher.matches() ? Long.parseLong(matcher.group(2)) : 0L;
    }

    private SeatDTO extractSeat(Ticket ticket) {
        return SeatDTO.builder()
                    .id(ticket.getSeat().getSeatCode())
                    .price(MoneyRules.normalize(ticket.getPrice()))
                    .currency(ticket.getCurrency())
                    .reserved(ticket.getReservationId() != null || ticket.getHoldTxId() != null)
                    .build();
    }

    private EventDTO convertEventToDTO(Event event) {
        return EventDTO.builder()
                        .eventId(event.getId())
                        .title(event.getTitle())
                        .location(event.getLocation())
                        .startTimeStamp(event.getStartTime().toInstant().toEpochMilli())
                        .endTimeStamp(event.getEndTime().toInstant().toEpochMilli())
                        .build();
    }
}