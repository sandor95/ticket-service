package hu.otp.ticket.service.main.api.it;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import hu.otp.ticket.service.coreapi.client.CoreApiClient;
import hu.otp.ticket.service.main.api.controller.EventQueryController;
import hu.otp.ticket.service.main.api.controller.ReservationController;
import hu.otp.ticket.service.ticketapi.client.TicketApiClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

class MainApiApplicationIT extends IntegrationTestSupport {

    @Autowired
    private ApplicationContext context;

    @Test
    void shouldStartWithControllersAndClientsWhenInfrastructureIsAvailable() {
        EventQueryController eventQueryController = context.getBean(EventQueryController.class);
        ReservationController reservationController = context.getBean(ReservationController.class);
        TicketApiClient ticketApiClient = context.getBean(TicketApiClient.class);
        CoreApiClient coreApiClient = context.getBean(CoreApiClient.class);

        assertNotNull(eventQueryController);
        assertNotNull(reservationController);
        assertNotNull(ticketApiClient);
        assertNotNull(coreApiClient);
    }
}
