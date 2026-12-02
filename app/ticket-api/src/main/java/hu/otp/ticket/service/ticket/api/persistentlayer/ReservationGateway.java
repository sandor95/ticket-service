package hu.otp.ticket.service.ticket.api.persistentlayer;

import hu.otp.ticket.service.ticket.api.model.Reservation;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@RequiredArgsConstructor
@Component
public class ReservationGateway {

    private final ReservationRepository repository;

    public Reservation save(Reservation reservation) {
        return repository.save(reservation);
    }
}