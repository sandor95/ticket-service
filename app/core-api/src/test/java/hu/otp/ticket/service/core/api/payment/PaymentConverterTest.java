package hu.otp.ticket.service.core.api.payment;

import static org.junit.jupiter.api.Assertions.*;

import hu.otp.ticket.service.core.api.model.Payment;
import hu.otp.ticket.service.core.api.model.PaymentStatus;
import hu.otp.ticket.service.core.api.payment.model.PaymentResponseDTO;
import org.junit.jupiter.api.Test;

class PaymentConverterTest {

    private final PaymentConverter converter = new PaymentConverter();

    @Test
    void shouldAnswerSuccessWhenPaymentIsPaid() {
        // given
        Payment payment = Payment.builder().paymentTransactionId("tx-5").status(PaymentStatus.PAID).build();

        // when
        PaymentResponseDTO dto = converter.convertToDTO(payment);

        // then
        assertTrue(dto.success());
        assertNull(dto.errorCode());
        assertEquals("tx-5", dto.paymentTransactionId());
    }

    @Test
    void shouldAnswerFailureWithCodeWhenPaymentIsRejected() {
        // given
        Payment payment = Payment.builder().paymentTransactionId("tx-6").status(PaymentStatus.REJECTED).errorCode(10101)
                                 .build();

        // when
        PaymentResponseDTO dto = converter.convertToDTO(payment);

        // then
        assertFalse(dto.success());
        assertEquals(10101, dto.errorCode());
    }
}
