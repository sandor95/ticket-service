package hu.otp.partner.hold;

import java.util.concurrent.ThreadLocalRandom;

import hu.otp.partner.persistentlayer.TicketRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ReservationIdConfiguration {

    // NOTE: random ids need no counter shared between instances; the unique key of RESERVATION_ID is the final guard
    @Bean
    public ReservationIdGenerator reservationIdGenerator(TicketRepository ticketRepository) {
        return new ReservationIdGenerator(ticketRepository,
                                          () -> ThreadLocalRandom.current().nextLong(1L, Integer.MAX_VALUE));
    }
}
