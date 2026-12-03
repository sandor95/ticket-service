package hu.otp.partner.hold;

import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class HoldExpiryJob {

    static final String LOCK_NAME = "partner-hold-expiry";

    private final SeatHoldService seatHoldService;

    private final int batchSize;

    public HoldExpiryJob(SeatHoldService seatHoldService, @Value("${partner.expiry-job.batch-size:100}") int batchSize) {
        this.seatHoldService = seatHoldService;
        this.batchSize = batchSize;
    }

    // NOTE: a fixed rate keeps rounds at most one interval apart (I3); every instance schedules the job,
    // and the cluster lock lets one instance run a round (ADR-0011)
    @Scheduled(fixedRateString = "${partner.expiry-job.interval:PT60S}",
               initialDelayString = "${partner.expiry-job.initial-delay:PT60S}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "${partner.expiry-job.lock-at-most-for:PT5M}",
                   lockAtLeastFor = "${partner.expiry-job.lock-at-least-for:PT30S}")
    public void expireHolds() {
        int total = 0;
        int cleared;
        do {
            cleared = seatHoldService.expireBatch(batchSize);
            total += cleared;
        } while (cleared == batchSize);
        log.info("Hold expiry round cleared {} expired holds", total);
    }
}
