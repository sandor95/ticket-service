package hu.otp.partner.it;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import hu.otp.partner.hold.SeatHoldController;
import hu.otp.partner.hold.SeatHoldService;
import hu.otp.partner.query.EventQueryController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

class PartnerApplicationIT extends PartnerIntegrationTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void shouldStartWithControllersAndServicesWhenInfrastructureIsAvailable() {
        EventQueryController eventQueryController = context.getBean(EventQueryController.class);
        SeatHoldController seatHoldController = context.getBean(SeatHoldController.class);
        SeatHoldService seatHoldService = context.getBean(SeatHoldService.class);

        assertNotNull(eventQueryController);
        assertNotNull(seatHoldController);
        assertNotNull(seatHoldService);
    }
}
