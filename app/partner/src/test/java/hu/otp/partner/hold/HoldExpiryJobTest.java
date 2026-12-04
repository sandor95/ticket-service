package hu.otp.partner.hold;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.*;

import java.lang.reflect.Method;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.annotation.Scheduled;

@ExtendWith(MockitoExtension.class)
class HoldExpiryJobTest {

    @Mock
    SeatHoldService seatHoldService;

    @Test
    void shouldTakeBatchesUntilOneIsNotFull() {
        // given
        HoldExpiryJob job = new HoldExpiryJob(seatHoldService, 2);
        when(seatHoldService.expireBatch(2)).thenReturn(2, 2, 1);

        // when
        job.expireHolds();

        // then
        verify(seatHoldService, times(3)).expireBatch(2);
    }

    @Test
    void shouldStopAfterAnEmptyBatch() {
        // given
        HoldExpiryJob job = new HoldExpiryJob(seatHoldService, 100);
        when(seatHoldService.expireBatch(100)).thenReturn(0);

        // when
        job.expireHolds();

        // then
        verify(seatHoldService).expireBatch(100);
    }

    @Test
    void shouldRunUnderTheClusterLockOnSchedule() throws NoSuchMethodException {
        // when
        Method method = HoldExpiryJob.class.getMethod("expireHolds");

        // then
        SchedulerLock lock = method.getAnnotation(SchedulerLock.class);
        Scheduled scheduled = method.getAnnotation(Scheduled.class);
        assertNotNull(scheduled);
        assertEquals(HoldExpiryJob.LOCK_NAME, lock.name());
        assertEquals("${partner.expiry-job.lock-at-most-for:PT5M}", lock.lockAtMostFor());
        assertEquals("${partner.expiry-job.lock-at-least-for:PT30S}", lock.lockAtLeastFor());
        assertEquals("${partner.expiry-job.interval:PT60S}", scheduled.fixedRateString());
    }
}
