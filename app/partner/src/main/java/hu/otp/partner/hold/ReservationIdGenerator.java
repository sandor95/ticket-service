package hu.otp.partner.hold;

import java.util.function.LongSupplier;

import hu.otp.partner.persistentlayer.TicketRepository;

public class ReservationIdGenerator {

    private final TicketRepository ticketRepository;

    private final LongSupplier candidates;

    public ReservationIdGenerator(TicketRepository ticketRepository, LongSupplier candidates) {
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
