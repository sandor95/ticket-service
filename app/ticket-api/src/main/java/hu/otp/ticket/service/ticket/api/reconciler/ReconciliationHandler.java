package hu.otp.ticket.service.ticket.api.reconciler;

import static hu.otp.ticket.service.ticket.api.model.ReservationStatus.*;

import hu.otp.ticket.service.core.api.client.model.PaymentStatusDTO;
import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.model.ReservationStatus;
import hu.otp.ticket.service.ticket.api.reservation.ReservationReasons;
import hu.otp.ticket.service.ticket.api.reservation.ReservationSettlement;
import hu.otp.ticket.service.ticket.api.reservation.ReservationTransitionService;
import hu.otp.ticket.service.ticket.api.reservation.model.RemoteOutcome;
import hu.otp.ticket.service.ticket.api.reservation.remote.PaymentGateway;
import hu.otp.ticket.service.ticket.api.reservation.remote.SeatGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// NOTE: the actions of plan section 5 by status; a row whose outcome stays unknown waits for the next round
@Slf4j
@RequiredArgsConstructor
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Service
public class ReconciliationHandler {

    private final SeatGateway seatGateway;

    private final PaymentGateway paymentGateway;

    private final ReservationTransitionService transitions;

    private final ReservationSettlement settlement;

    private final ReconciliationJournal journal;

    public void handle(Reservation reservation) {
        switch (reservation.getStatus()) {
            case PENDING -> cancel(reservation, ReservationReasons.HOLD_OUTCOME_UNKNOWN);
            case HELD -> checkPayment(reservation);
            case PAID -> confirm(reservation);
            case CANCELLING -> settleCancel(reservation, transitions.cancellingReason(reservation));
            case REFUND_PENDING -> settleRefund(reservation);
            default -> waitFor(reservation, "nothing to reconcile");
        }
    }

    private void checkPayment(Reservation reservation) {
        RemoteOutcome<PaymentStatusDTO> outcome = paymentGateway.status(reservation);
        if (outcome.kind() != RemoteOutcome.Kind.SUCCESS) {
            waitFor(reservation, "payment status unknown");
            return;
        }
        PaymentStatusDTO payment = outcome.value();
        switch (payment.getStatus()) {
            case NOT_FOUND -> voidPayment(reservation);
            case REFUNDED -> journal.alert(reservation, "core-api reports the payment REFUNDED while the row is HELD");
            case IN_PROGRESS -> waitFor(reservation, "payment in progress");
            default -> settleByPayment(reservation, payment);
        }
    }

    private void voidPayment(Reservation reservation) {
        RemoteOutcome<PaymentStatusDTO> outcome = paymentGateway.voidPayment(reservation);
        if (outcome.kind() != RemoteOutcome.Kind.SUCCESS) {
            waitFor(reservation, "void outcome unknown");
            return;
        }
        settleByPayment(reservation, outcome.value());
    }

    // NOTE: PAID, REJECTED and VOIDED settle the row; any other reported status waits
    private void settleByPayment(Reservation reservation, PaymentStatusDTO payment) {
        switch (payment.getStatus()) {
            case PAID -> {
                move(reservation, PAID, ReservationReasons.PAYMENT_FOUND_PAID);
                confirm(reservation);
            }
            case REJECTED -> cancel(reservation, ReservationReasons.paymentRejected(payment.getErrorCode()));
            case VOIDED -> cancel(reservation, ReservationReasons.PAYMENT_VOIDED);
            default -> waitFor(reservation, "payment " + payment.getStatus());
        }
    }

    private void confirm(Reservation reservation) {
        RemoteOutcome<Long> outcome = seatGateway.confirm(reservation);
        switch (outcome.kind()) {
            case SUCCESS -> {
                reservation.setPartnerReservationId(outcome.value());
                move(reservation, CONFIRMED, ReservationReasons.saleConfirmed(outcome.value()));
            }
            case REJECTED -> {
                move(reservation, REFUND_PENDING, ReservationReasons.confirmRejected(outcome.errorCode()));
                settleRefund(reservation);
            }
            default -> waitFor(reservation, "confirm outcome unknown");
        }
    }

    private void cancel(Reservation reservation, String reason) {
        move(reservation, CANCELLING, reason);
        settleCancel(reservation, reason);
    }

    private void settleCancel(Reservation reservation, String reason) {
        if (settlement.cancel(reservation, reason)) {
            journal.moved(reservation, CANCELLING);
        }
    }

    private void settleRefund(Reservation reservation) {
        if (settlement.refund(reservation)) {
            journal.moved(reservation, REFUND_PENDING);
        }
    }

    private void move(Reservation reservation, ReservationStatus target, String reason) {
        ReservationStatus source = reservation.getStatus();
        transitions.move(reservation, target, reason);
        journal.moved(reservation, source);
    }

    private static void waitFor(Reservation reservation, String why) {
        log.info("Reservation {} stays {}: {}", reservation.getTransactionId(), reservation.getStatus(), why);
    }
}
