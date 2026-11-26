package hu.otp.ticket.service.ticket.api.it;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import hu.otp.ticket.service.coreapi.client.CoreApiClient;
import hu.otp.ticket.service.partner.client.PartnerClient;
import hu.otp.ticket.service.ticket.api.partnerquery.EventQueryController;
import hu.otp.ticket.service.ticket.api.reservation.ReservationController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

class TicketApiApplicationIT extends IntegrationTestSupport {

    @Autowired
    private ApplicationContext context;

    @Test
    void shouldStartWithControllersAndClientsWhenInfrastructureIsAvailable() {
        EventQueryController eventQueryController = context.getBean(EventQueryController.class);
        ReservationController reservationController = context.getBean(ReservationController.class);
        PartnerClient partnerClient = context.getBean(PartnerClient.class);
        CoreApiClient coreApiClient = context.getBean(CoreApiClient.class);

        assertNotNull(eventQueryController);
        assertNotNull(reservationController);
        assertNotNull(partnerClient);
        assertNotNull(coreApiClient);
    }
}
