package hu.otp.ticket.service.journal.it;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import hu.otp.ticket.service.journal.consumer.QueueListener;
import hu.otp.ticket.service.journal.persistentlayer.JournalRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

class JournalConsumerApplicationIT extends IntegrationTestSupport {

    @Autowired
    private ApplicationContext context;

    @Test
    void shouldStartWithListenerAndRepositoryWhenInfrastructureIsAvailable() {
        QueueListener listener = context.getBean(QueueListener.class);
        JournalRepository repository = context.getBean(JournalRepository.class);

        assertNotNull(listener);
        assertNotNull(repository);
    }
}
