package hu.otp.ticket.service.journal.consumer;

import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalDbModel;
import hu.otp.ticket.service.journal.persistentlayer.JournalRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@RequiredArgsConstructor
@Service
public class JournalServiceImpl implements JournalService {

    private final JournalRepository journalRepository;

    private final JournalMapper journalMapper;

    @Transactional
    @Override
    public void saveJournal(Journal journal) {
        JournalDbModel dbModel = journalMapper.toDbModel(journal);
        journalRepository.save(dbModel);
        log.info("Journal entry stored, type: {}", journal.getType());
    }
}
