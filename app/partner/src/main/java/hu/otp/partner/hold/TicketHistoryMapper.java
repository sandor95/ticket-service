package hu.otp.partner.hold;

import hu.otp.partner.common.model.Ticket;
import hu.otp.partner.common.model.TicketAction;
import hu.otp.partner.common.model.TicketHistory;
import hu.otp.partner.hold.model.TicketRequest;
import hu.otp.ticket.service.mapping.MapperDefaults;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(config = MapperDefaults.class)
public interface TicketHistoryMapper {

    // NOTE: the database generates the id and sets the creation time
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "ticketId", source = "ticket.id")
    @Mapping(target = "eventId", source = "ticket.event.id")
    @Mapping(target = "seatCode", source = "ticket.seat.seatCode")
    @Mapping(target = "transactionId", source = "request.transactionId")
    @Mapping(target = "caller", source = "request.caller")
    @Mapping(target = "action", source = "action")
    @Mapping(target = "reason", source = "reason")
    TicketHistory toHistory(Ticket ticket, TicketRequest request, TicketAction action, String reason);
}
