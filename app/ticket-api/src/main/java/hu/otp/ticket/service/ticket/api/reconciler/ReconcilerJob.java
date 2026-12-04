package hu.otp.ticket.service.ticket.api.reconciler;

import lombok.RequiredArgsConstructor;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@RequiredArgsConstructor
@Component
public class ReconcilerJob {

    static final String LOCK_NAME = "ticket-api-reconciler";

    private final Reconciler reconciler;

    // NOTE: every instance schedules the round; the cluster lock lets one instance run it (plan section 5, ADR-0011)
    @Scheduled(fixedRateString = "${reconciler.interval:PT60S}", initialDelayString = "${reconciler.initial-delay:PT60S}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "${reconciler.lock-at-most-for:PT10M}",
                   lockAtLeastFor = "${reconciler.lock-at-least-for:PT30S}")
    public void reconcile() {
        reconciler.runRound();
    }
}
