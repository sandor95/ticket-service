package hu.otp.ticket.service.ticket.api.reservation;

import hu.otp.ticket.service.mapping.MapperDefaults;
import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.model.ReservationHistory;
import hu.otp.ticket.service.ticket.api.model.ReservationStatus;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(config = MapperDefaults.class)
public interface ReservationHistoryMapper {

    // NOTE: the database sets the creation time
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "transactionId", source = "reservation.transactionId")
    @Mapping(target = "eventId", source = "reservation.eventId")
    @Mapping(target = "seatCode", source = "reservation.seatCode")
    @Mapping(target = "userId", source = "reservation.userId")
    @Mapping(target = "fromStatus", source = "fromStatus")
    @Mapping(target = "toStatus", source = "toStatus")
    @Mapping(target = "reason", source = "reason")
    ReservationHistory toHistory(Reservation reservation, ReservationStatus fromStatus, ReservationStatus toStatus,
                                 String reason);
}
