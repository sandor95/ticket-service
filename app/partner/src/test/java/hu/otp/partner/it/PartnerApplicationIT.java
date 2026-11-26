package hu.otp.partner.it;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import hu.otp.partner.query.EventQueryController;
import hu.otp.partner.reservation.ReservationController;
import hu.otp.partner.reservation.ReservationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

class PartnerApplicationIT extends PartnerIntegrationTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void shouldStartWithControllersAndServicesWhenInfrastructureIsAvailable() {
        EventQueryController eventQueryController = context.getBean(EventQueryController.class);
        ReservationController reservationController = context.getBean(ReservationController.class);
        ReservationService reservationService = context.getBean(ReservationService.class);

        assertNotNull(eventQueryController);
        assertNotNull(reservationController);
        assertNotNull(reservationService);
    }
}
