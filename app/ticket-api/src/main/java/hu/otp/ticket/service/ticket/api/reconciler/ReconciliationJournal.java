package hu.otp.ticket.service.ticket.api.reconciler;

import static hu.otp.ticket.service.ticket.api.TicketApiApplication.APP_NAME;

import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalType;
import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.model.ReservationStatus;
import hu.otp.ticket.service.util.Util;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

// NOTE: plan section 5: every status change of the reconciler is a RECONCILIATION entry; an alert is an ERROR entry
@Slf4j
@RequiredArgsConstructor
@Component
public class ReconciliationJournal {

    private final JournalService journalService;

    public void moved(Reservation reservation, ReservationStatus source) {
        save(JournalType.RECONCILIATION, reservation, "Reservation " + reservation.getTransactionId() + " moved from "
                                                      + source + " to " + reservation.getStatus() + " by the reconciler");
    }

    public void alert(Reservation reservation, String problem) {
        String content = "Reservation " + reservation.getTransactionId() + " needs attention: " + problem;
        log.error(content);
        save(JournalType.ERROR, reservation, content);
    }

    private void save(JournalType type, Reservation reservation, String content) {
        journalService.save(Journal.builder()
                                   .application(APP_NAME)
                                   .type(type)
                                   .timestamp(Util.sysdate())
                                   .user(String.valueOf(reservation.getUserId()))
                                   .content(content)
                                   .build());
    }
}
