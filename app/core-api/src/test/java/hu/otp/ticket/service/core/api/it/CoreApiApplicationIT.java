package hu.otp.ticket.service.core.api.it;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import hu.otp.ticket.service.core.api.payment.PaymentController;
import hu.otp.ticket.service.core.api.tokenvalidation.TokenValidationController;
import hu.otp.ticket.service.journal.JournalService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

class CoreApiApplicationIT extends IntegrationTestSupport {

    @Autowired
    private ApplicationContext context;

    @Test
    void shouldStartWithControllersAndJournalWhenInfrastructureIsAvailable() {
        PaymentController paymentController = context.getBean(PaymentController.class);
        TokenValidationController tokenValidationController = context.getBean(TokenValidationController.class);
        JournalService journalService = context.getBean(JournalService.class);

        assertNotNull(paymentController);
        assertNotNull(tokenValidationController);
        assertNotNull(journalService);
    }
}
