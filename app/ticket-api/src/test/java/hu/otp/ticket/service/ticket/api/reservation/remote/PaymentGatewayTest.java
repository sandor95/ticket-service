package hu.otp.ticket.service.ticket.api.reservation.remote;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

import hu.otp.ticket.service.core.api.client.model.PaymentRequestDTO;
import hu.otp.ticket.service.core.api.client.model.PaymentResponseDTO;
import hu.otp.ticket.service.core.api.client.model.PaymentStatusDTO;
import hu.otp.ticket.service.coreapi.client.CoreApiClient;
import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.reservation.model.RemoteOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

@ExtendWith(MockitoExtension.class)
class PaymentGatewayTest {

    private static final String TX = "tx-1";

    private static final String TOKEN = "token";

    @Mock
    private CoreApiClient coreApiClient;

    @Spy
    private PaymentRequestMapper paymentRequestMapper = new PaymentRequestMapperImpl();

    @InjectMocks
    private PaymentGateway paymentGateway;

    private final Reservation reservation = Reservation.builder()
                                                       .transactionId(TX)
                                                       .userId(2000L)
                                                       .cardId("C0002")
                                                       .amount(new BigDecimal("2500"))
                                                       .currency("HUF")
                                                       .build();

    @Test
    void shouldPayTheStoredAmountWithTheTransactionId() {
        // given
        when(coreApiClient.pay(any(), any())).thenReturn(payment(true));
        ArgumentCaptor<PaymentRequestDTO> request = ArgumentCaptor.forClass(PaymentRequestDTO.class);

        // when
        RemoteOutcome<Boolean> outcome = paymentGateway.pay(reservation, TOKEN);

        // then
        assertEquals(RemoteOutcome.success(true), outcome);
        verify(coreApiClient).pay(request.capture(), any());
        PaymentRequestDTO sent = request.getValue();
        assertEquals(List.of(new BigDecimal("2500"), "HUF", "C0002", 2000L, TX),
                     List.of(sent.getAmount(), sent.getCurrency(), sent.getCardId(), sent.getUserId(),
                             sent.getPaymentTransactionId()));
    }

    @Test
    void shouldTreatUnsuccessfulPaymentAnswerAsUnknown() {
        when(coreApiClient.pay(any(), any())).thenReturn(payment(false));

        assertEquals(RemoteOutcome.unknown(), paymentGateway.pay(reservation, TOKEN));
    }

    @Test
    void shouldTreatEmptyPaymentAnswerAsUnknown() {
        when(coreApiClient.pay(any(), any())).thenReturn(null);

        assertEquals(RemoteOutcome.unknown(), paymentGateway.pay(reservation, TOKEN));
    }

    @ParameterizedTest
    @CsvSource({"400, 10100, REJECTED", "400, 10101, REJECTED", "400, 10102, REJECTED", "400, 10103, REJECTED",
        "400, 10104, REJECTED", "400, 10105, REJECTED", "401, 10050, REJECTED", "401, 10051, REJECTED",
        "409, 10107, REJECTED", "409, 10110, REJECTED", "409, 10106, UNKNOWN", "409, 10108, UNKNOWN", "409, 10109, UNKNOWN",
        "500, 10101, UNKNOWN"})
    void shouldClassifyThePaymentError(int status, int code, RemoteOutcome.Kind kind) {
        when(coreApiClient.pay(any(), any())).thenThrow(RemoteErrors.error(status, code));

        assertEquals(kind, paymentGateway.pay(reservation, TOKEN).kind());
    }

    @Test
    void shouldConfirmTheRefund() {
        when(coreApiClient.refundPayment(TX)).thenReturn(status(PaymentStatusDTO.StatusEnum.REFUNDED));

        assertEquals(RemoteOutcome.success(true), paymentGateway.refund(reservation));
    }

    @Test
    void shouldTreatOtherRefundStatusAsUnknown() {
        when(coreApiClient.refundPayment(TX)).thenReturn(status(PaymentStatusDTO.StatusEnum.PAID));

        assertEquals(RemoteOutcome.unknown(), paymentGateway.refund(reservation));
    }

    @Test
    void shouldTreatEmptyRefundAnswerAsUnknown() {
        when(coreApiClient.refundPayment(TX)).thenReturn(null);

        assertEquals(RemoteOutcome.unknown(), paymentGateway.refund(reservation));
    }

    @Test
    void shouldRejectRefusedRefundWithAnyCode() {
        when(coreApiClient.refundPayment(TX)).thenThrow(RemoteErrors.error(409, 10108));

        assertEquals(RemoteOutcome.rejected(10108), paymentGateway.refund(reservation));
    }

    @Test
    void shouldReportTheStoredPaymentStatus() {
        PaymentStatusDTO paid = status(PaymentStatusDTO.StatusEnum.PAID);
        when(coreApiClient.getPaymentStatus(TX)).thenReturn(paid);

        assertEquals(RemoteOutcome.success(paid), paymentGateway.status(reservation));
    }

    @Test
    void shouldTreatStatusAnswerWithoutStatusAsUnknown() {
        when(coreApiClient.getPaymentStatus(TX)).thenReturn(new PaymentStatusDTO());

        assertEquals(RemoteOutcome.unknown(), paymentGateway.status(reservation));
    }

    @Test
    void shouldTreatEmptyStatusAnswerAsUnknown() {
        when(coreApiClient.getPaymentStatus(TX)).thenReturn(null);

        assertEquals(RemoteOutcome.unknown(), paymentGateway.status(reservation));
    }

    @Test
    void shouldTreatFailedStatusQueryAsUnknown() {
        when(coreApiClient.getPaymentStatus(TX)).thenThrow(RemoteErrors.error(500, ""));

        assertEquals(RemoteOutcome.unknown(), paymentGateway.status(reservation));
    }

    @Test
    void shouldReportTheVoidedPayment() {
        PaymentStatusDTO voided = status(PaymentStatusDTO.StatusEnum.VOIDED);
        when(coreApiClient.voidPayment(TX)).thenReturn(voided);

        assertEquals(RemoteOutcome.success(voided), paymentGateway.voidPayment(reservation));
    }

    @Test
    void shouldReportThePaidPaymentThatCannotBeVoided() {
        when(coreApiClient.voidPayment(TX)).thenThrow(conflict("{\"status\":\"PAID\"}"));

        assertEquals(PaymentStatusDTO.StatusEnum.PAID, paymentGateway.voidPayment(reservation).value().getStatus());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"errorCode\":10109}", "{\"status\":\"REFUNDED\"}", "<html/>"})
    void shouldTreatOtherConflictsOfTheVoidAsUnknown(String body) {
        when(coreApiClient.voidPayment(TX)).thenThrow(conflict(body));

        assertEquals(RemoteOutcome.unknown(), paymentGateway.voidPayment(reservation));
    }

    @Test
    void shouldTreatFailedVoidAsUnknown() {
        when(coreApiClient.voidPayment(TX)).thenThrow(RemoteErrors.error(500, ""));

        assertEquals(RemoteOutcome.unknown(), paymentGateway.voidPayment(reservation));
    }

    private static HttpClientErrorException conflict(String body) {
        return HttpClientErrorException.create(HttpStatus.CONFLICT, "Conflict", HttpHeaders.EMPTY,
                                               body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }

    private static PaymentResponseDTO payment(boolean success) {
        PaymentResponseDTO answer = new PaymentResponseDTO();
        answer.setSuccess(success);
        return answer;
    }

    private static PaymentStatusDTO status(PaymentStatusDTO.StatusEnum status) {
        PaymentStatusDTO answer = new PaymentStatusDTO();
        answer.setStatus(status);
        return answer;
    }
}
