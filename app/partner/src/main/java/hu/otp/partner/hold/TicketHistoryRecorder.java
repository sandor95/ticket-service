package hu.otp.partner.hold;

import hu.otp.partner.common.model.Ticket;
import hu.otp.partner.common.model.TicketAction;
import hu.otp.partner.hold.model.TicketRequest;
import hu.otp.partner.persistentlayer.TicketHistoryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@RequiredArgsConstructor
@Component
public class TicketHistoryRecorder {

    private final TicketHistoryRepository historyRepository;

    private final TicketHistoryMapper historyMapper;

    public void record(Ticket ticket, TicketRequest request, TicketAction action, String reason) {
        historyRepository.save(historyMapper.toHistory(ticket, request, action, reason));
        log.info("Ticket {} {} by {} with transaction {}: {}", ticket.getId(), action, request.caller(),
                 request.transactionId(), reason);
    }
}
