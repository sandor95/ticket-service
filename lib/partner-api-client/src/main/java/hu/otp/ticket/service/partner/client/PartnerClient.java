package hu.otp.ticket.service.partner.client;

import hu.otp.ticket.service.partner.client.api.EventQueryControllerApi;
import hu.otp.ticket.service.partner.client.api.ReservationControllerApi;
import hu.otp.ticket.service.partner.client.api.SeatHoldControllerApi;
import hu.otp.ticket.service.partner.client.model.CancelRequestDTO;
import hu.otp.ticket.service.partner.client.model.EventDataDTO;
import hu.otp.ticket.service.partner.client.model.EventDetailsDataDTO;
import hu.otp.ticket.service.partner.client.model.ReservationDTO;
import hu.otp.ticket.service.partner.client.model.TicketStatusDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Component
public class PartnerClient {

    private final EventQueryControllerApi eventQueryApi;

    private final ReservationControllerApi reservationApi;

    private final SeatHoldControllerApi seatHoldApi;

    @Autowired
    public PartnerClient(ApiClient apiClient) {
        this.eventQueryApi = new EventQueryControllerApi(apiClient);
        this.reservationApi = new ReservationControllerApi(apiClient);
        this.seatHoldApi = new SeatHoldControllerApi(apiClient);
    }

    public EventDataDTO getEvents() {
        return eventQueryApi.getEvents();
    }

    public EventDetailsDataDTO getEvent(Long eventId) {
        return eventQueryApi.getEvent(eventId);
    }

    public ReservationDTO reserveSeat(String eventId, String seatId) {
        return reservationApi.reserve(eventId, seatId);
    }

    public TicketStatusDTO holdSeat(String eventId, String seatCode, String transactionId) {
        return seatHoldApi.hold(eventId, seatCode, transactionId);
    }

    public TicketStatusDTO confirmSeat(String eventId, String seatCode, String transactionId) {
        return seatHoldApi.confirm(eventId, seatCode, transactionId);
    }

    public TicketStatusDTO cancelSeat(String eventId, String seatCode, String transactionId, String reason) {
        return seatHoldApi.cancel(eventId, seatCode, transactionId, new CancelRequestDTO().reason(reason));
    }
}
