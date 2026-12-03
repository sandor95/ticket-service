package hu.otp.partner.hold;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongSupplier;

import hu.otp.partner.persistentlayer.TicketRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class ReservationIdGenerator {

    private final TicketRepository ticketRepository;

    private final LongSupplier candidates;

    // NOTE: random ids need no counter shared between instances; the unique key of RESERVATION_ID is the final guard
    @Autowired
    public ReservationIdGenerator(TicketRepository ticketRepository) {
        this(ticketRepository, () -> ThreadLocalRandom.current().nextLong(1L, Integer.MAX_VALUE));
    }

    ReservationIdGenerator(TicketRepository ticketRepository, LongSupplier candidates) {
        this.ticketRepository = ticketRepository;
        this.candidates = candidates;
    }

    public Long next() {
        long reservationId = candidates.getAsLong();
        while (ticketRepository.existsByReservationId(reservationId)) {
            reservationId = candidates.getAsLong();
        }
        return reservationId;
    }
}
