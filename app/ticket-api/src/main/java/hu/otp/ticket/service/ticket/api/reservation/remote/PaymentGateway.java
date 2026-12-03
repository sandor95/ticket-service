package hu.otp.ticket.service.ticket.api.reservation.remote;

import java.util.Map;
import java.util.Set;

import hu.otp.ticket.service.core.api.client.model.PaymentRequestDTO;
import hu.otp.ticket.service.core.api.client.model.PaymentResponseDTO;
import hu.otp.ticket.service.core.api.client.model.PaymentStatusDTO;
import hu.otp.ticket.service.coreapi.client.CoreApiClient;
import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.reservation.model.RemoteOutcome;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Component
public class PaymentGateway {

    private static final Map<Integer, Set<Integer>> PAY_REJECTIONS = Map.of(
            400, Set.of(10100, 10101, 10102, 10103, 10104, 10105),
            401, Set.of(10050, 10051),
            409, Set.of(10107, 10110));

    // NOTE: a 409 of a refund is a state that needs an operator, not a retry (plan section 3.3)
    private static final Map<Integer, Set<Integer>> REFUND_REJECTIONS = Map.of(409, RemoteCall.ANY_CODE);

    private final CoreApiClient coreApiClient;

    public RemoteOutcome<Boolean> pay(Reservation reservation, String token) {
        return RemoteCall.classify("Payment of " + reservation.getTransactionId(),
                                   () -> paid(coreApiClient.pay(paymentRequest(reservation), token)), PAY_REJECTIONS);
    }

    public RemoteOutcome<Boolean> refund(Reservation reservation) {
        return RemoteCall.classify("Refund of " + reservation.getTransactionId(),
                                   () -> refunded(coreApiClient.refundPayment(reservation.getTransactionId())),
                                   REFUND_REJECTIONS);
    }

    private static RemoteOutcome<Boolean> paid(PaymentResponseDTO answer) {
        return answer != null && Boolean.TRUE.equals(answer.getSuccess()) ? RemoteOutcome.success(true) : RemoteOutcome.unknown();
    }

    private static RemoteOutcome<Boolean> refunded(PaymentStatusDTO answer) {
        return answer != null && answer.getStatus() == PaymentStatusDTO.StatusEnum.REFUNDED
                ? RemoteOutcome.success(true) : RemoteOutcome.unknown();
    }

    private static PaymentRequestDTO paymentRequest(Reservation reservation) {
        PaymentRequestDTO request = new PaymentRequestDTO();
        request.setAmount(reservation.getAmount());
        request.setCurrency(reservation.getCurrency());
        request.setCardId(reservation.getCardId());
        request.setUserId(reservation.getUserId());
        request.setPaymentTransactionId(reservation.getTransactionId());
        return request;
    }
}
