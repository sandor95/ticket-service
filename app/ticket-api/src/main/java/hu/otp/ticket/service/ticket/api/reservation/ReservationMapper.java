package hu.otp.ticket.service.ticket.api.reservation;

import static hu.otp.ticket.service.Const.BUDAPEST_ZONE_ID;

import java.time.Instant;
import java.time.ZonedDateTime;

import hu.otp.ticket.service.mapping.MapperDefaults;
import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.reservation.model.ReservationDTO;
import hu.otp.ticket.service.ticket.api.reservation.model.ReservationResponseDTO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(config = MapperDefaults.class)
public interface ReservationMapper {

    @Mapping(target = "startTime", source = "eventStart")
    @Mapping(target = "endTime", source = "eventEnd")
    @Mapping(target = "success", constant = "true")
    @Mapping(target = "errorCode", ignore = true)
    ReservationResponseDTO toResponse(Reservation reservation);

    // NOTE: the reservation flow and the database set the ignored fields; ignoring them keeps the builder defaults
    // of status, attempts and version
    @Mapping(target = "eventStart", source = "startTime")
    @Mapping(target = "eventEnd", source = "endTime")
    @Mapping(target = "status", ignore = true)
    @Mapping(target = "holdExpiresAt", ignore = true)
    @Mapping(target = "partnerReservationId", ignore = true)
    @Mapping(target = "attempts", ignore = true)
    @Mapping(target = "version", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "updatedAt", ignore = true)
    Reservation toPendingReservation(ReservationDTO dto);

    default ZonedDateTime toBudapestTime(Instant time) {
        return time == null ? null : time.atZone(BUDAPEST_ZONE_ID);
    }

    default Instant toInstant(ZonedDateTime time) {
        return time == null ? null : time.toInstant();
    }
}
