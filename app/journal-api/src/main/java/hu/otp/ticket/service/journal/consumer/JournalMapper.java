package hu.otp.ticket.service.journal.consumer;

import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalDbModel;
import hu.otp.ticket.service.mapping.MapperDefaults;
import org.mapstruct.Mapper;

@Mapper(config = MapperDefaults.class)
public interface JournalMapper {

    JournalDbModel toDbModel(Journal journal);
}
