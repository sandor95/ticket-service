package hu.otp.ticket.service.ticket.api.reconciler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;

import java.lang.reflect.Method;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.annotation.Scheduled;

@ExtendWith(MockitoExtension.class)
class ReconcilerJobTest {

    @Mock
    private Reconciler reconciler;

    @Test
    void shouldRunOneRound() {
        // when
        new ReconcilerJob(reconciler).reconcile();

        // then
        verify(reconciler).runRound();
    }

    @Test
    void shouldRunUnderTheClusterLockOnSchedule() throws NoSuchMethodException {
        // when
        Method method = ReconcilerJob.class.getMethod("reconcile");

        // then
        SchedulerLock lock = method.getAnnotation(SchedulerLock.class);
        Scheduled scheduled = method.getAnnotation(Scheduled.class);
        assertEquals("ticket-api-reconciler", lock.name());
        assertEquals("${reconciler.lock-at-most-for:PT10M}", lock.lockAtMostFor());
        assertEquals("${reconciler.lock-at-least-for:PT30S}", lock.lockAtLeastFor());
        assertEquals("${reconciler.interval:PT60S}", scheduled.fixedRateString());
        assertEquals("${reconciler.initial-delay:PT60S}", scheduled.initialDelayString());
    }
}
