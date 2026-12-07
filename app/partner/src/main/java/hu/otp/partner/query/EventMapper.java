package hu.otp.partner.query;

import java.time.ZonedDateTime;

import hu.otp.partner.common.model.Event;
import hu.otp.partner.query.model.EventDTO;
import hu.otp.ticket.service.mapping.MapperDefaults;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(config = MapperDefaults.class)
public interface EventMapper {

    @Mapping(target = "eventId", source = "id")
    @Mapping(target = "startTimeStamp", source = "startTime")
    @Mapping(target = "endTimeStamp", source = "endTime")
    EventDTO toEventDTO(Event event);

    default Long toEpochMilli(ZonedDateTime time) {
        return time.toInstant().toEpochMilli();
    }
}
