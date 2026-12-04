package hu.otp.ticket.service.ticketapi.client;

import java.util.List;

import hu.otp.ticket.service.ticket.api.client.ApiClient;
import hu.otp.ticket.service.ticket.api.client.api.EventQueryControllerApi;
import hu.otp.ticket.service.ticket.api.client.api.ReservationControllerApi;
import hu.otp.ticket.service.ticket.api.client.model.EventDTO;
import hu.otp.ticket.service.ticket.api.client.model.EventDetailsDTO;
import hu.otp.ticket.service.ticket.api.client.model.ReservationResponseDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Component
public class TicketApiClient {

    private final EventQueryControllerApi eventQueryControllerApi;

    private final ReservationControllerApi reservationControllerApi;

    @Autowired
    public TicketApiClient(ApiClient apiClient) {
        this.eventQueryControllerApi = new EventQueryControllerApi(apiClient);
        this.reservationControllerApi = new ReservationControllerApi(apiClient);
    }

    public List<EventDTO> getAllEvents(Long userId, String token) {
        return eventQueryControllerApi.getAllEvents(userId, token);
    }

    public EventDetailsDTO getEventDetails(Long userId, Long eventId, String token) {
        return eventQueryControllerApi.getEvent(userId, eventId, token);
    }

    // NOTE: mirrors the generated client operation, whose parameters are those of the ticket-api endpoint;
    // the status is kept, because a 202 (outcome pending) is passed through to the client
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ResponseEntity<ReservationResponseDTO> reserveSeat(Long eventId, String seatCode, Long userId, String cardId,
                                                              String token) {
        return reservationControllerApi.reserveSeatWithHttpInfo(eventId, seatCode, userId, cardId, token);
    }
}