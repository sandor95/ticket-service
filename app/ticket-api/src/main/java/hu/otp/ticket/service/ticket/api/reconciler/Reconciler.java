package hu.otp.ticket.service.ticket.api.reconciler;

import java.time.Duration;
import java.util.List;

import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.persistentlayer.ReservationRepository;
import hu.otp.ticket.service.ticket.api.reservation.ReservationLockService;
import hu.otp.ticket.service.ticket.api.reservation.ReservationTransitionService;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationConflictException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// NOTE: one round of plan section 5; the caller holds the cluster lock
@Slf4j
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Service
public class Reconciler {

    private final ReservationRepository reservationRepository;

    private final ReservationTransitionService transitions;

    private final ReservationLockService lockService;

    private final ReconciliationHandler handler;

    private final ReconciliationJournal journal;

    private final Duration minAge;

    private final int batchSize;

    private final Duration roundBudget;

    private final int alertAttempts;

    public Reconciler(ReservationRepository reservationRepository, ReservationTransitionService transitions,
                      ReservationLockService lockService, ReconciliationHandler handler, ReconciliationJournal journal,
                      @Value("${reconciler.min-age:PT3M}") Duration minAge,
                      @Value("${reconciler.batch-size:50}") int batchSize,
                      @Value("${reconciler.round-budget:PT7M}") Duration roundBudget,
                      @Value("${reconciler.alert-attempts:20}") int alertAttempts) {
        this.reservationRepository = reservationRepository;
        this.transitions = transitions;
        this.lockService = lockService;
        this.handler = handler;
        this.journal = journal;
        this.minAge = minAge;
        this.batchSize = batchSize;
        this.roundBudget = roundBudget;
        this.alertAttempts = alertAttempts;
    }

    // NOTE: the budget is an elapsed duration on this instance, not a point in time, so the instance clock measures it
    public int runRound() {
        int releasedLocks = lockService.releaseStaleLocks(minAge);
        List<Reservation> due = reservationRepository.findDueForReconciliation(minAge.toMillis(), batchSize);
        long deadline = System.nanoTime() + roundBudget.toNanos();
        int handled = 0;
        for (Reservation reservation : due) {
            if (System.nanoTime() - deadline >= 0) {
                log.warn("Reconciler round budget {} passed; the remaining rows wait for the next round", roundBudget);
                break;
            }
            handled += reconcile(reservation) ? 1 : 0;
        }
        log.info("Reconciler round: {} stale locks released, {} of {} due rows handled", releasedLocks, handled, due.size());
        return handled;
    }

    private boolean reconcile(Reservation reservation) {
        try {
            transitions.countAttempt(reservation);
            if (reservation.getAttempts() >= alertAttempts) {
                journal.alert(reservation, "still " + reservation.getStatus() + " after " + reservation.getAttempts()
                                           + " reconciliation attempts");
            }
            handler.handle(reservation);
            return true;
        } catch (ReservationConflictException ex) {
            log.info("Reservation {} was moved by another writer during the round", reservation.getTransactionId());
            return false;
        } catch (RuntimeException ex) {
            // NOTE: one failing row must not stop the round; it waits for the next round
            log.error("Reconciliation of {} failed", reservation.getTransactionId(), ex);
            return false;
        }
    }
}
