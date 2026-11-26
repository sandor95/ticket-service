package hu.otp.ticket.service.core.api.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;

import hu.otp.ticket.service.core.api.exception.TokenError;
import hu.otp.ticket.service.core.api.exception.TokenException;
import hu.otp.ticket.service.core.api.model.Payment;
import hu.otp.ticket.service.core.api.payment.PaymentController;
import hu.otp.ticket.service.core.api.payment.PaymentConverter;
import hu.otp.ticket.service.core.api.payment.PaymentService;
import hu.otp.ticket.service.core.api.payment.exception.PaymentError;
import hu.otp.ticket.service.core.api.payment.exception.PaymentException;
import hu.otp.ticket.service.core.api.payment.model.PaymentRequestDTO;
import hu.otp.ticket.service.core.api.payment.model.PaymentResponseDTO;
import hu.otp.ticket.service.core.api.tokenvalidation.validator.UserTokenValidator;
import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.model.Currency;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = PaymentController.class)
class PaymentContractTest {

    private static final String PAY_PATH = "/pay";

    private static final String USER_TOKEN_HEADER = "x-user-token";

    private static final String USER_TOKEN = "dGVzenQuYWxhZGFyQG90cG1vYmlsLmNvbSYxMDAwJkY2N0MyQkNCRkNGQTMwRkNDQjM2RjcyRENBMjJBODE3";

    private static final PaymentRequestDTO PAYMENT_REQUEST = PaymentRequestDTO.builder()
                                                                              .userId(1000L)
                                                                              .cardId("C0001")
                                                                              .amount(1000L)
                                                                              .currency(Currency.HUF)
                                                                              .paymentTransactionId("tx-0001")
                                                                              .build();

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean(name = "tokenValidator")
    private UserTokenValidator tokenValidator;

    @MockitoBean
    private PaymentConverter paymentConverter;

    @MockitoBean
    private PaymentService paymentService;

    @MockitoBean
    private JournalService journalService;

    @Test
    void shouldReturnSuccessWhenPaymentIsApproved() throws Exception {
        Payment payment = Payment.builder().paymentTransactionId(PAYMENT_REQUEST.paymentTransactionId()).build();
        PaymentResponseDTO approvedResponse = PaymentResponseDTO.builder()
                                                                .success(true)
                                                                .paymentTransactionId(PAYMENT_REQUEST.paymentTransactionId())
                                                                .build();
        when(paymentConverter.convertToEntity(PAYMENT_REQUEST)).thenReturn(payment);
        when(paymentService.pay(payment)).thenReturn(payment);
        when(paymentConverter.convertToDTO(payment)).thenReturn(approvedResponse);
        String expectedBody = ContractJson.read("pay-success.json");

        MockHttpServletResponse response = performPay(ContractJson.read("pay-request.json"));

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(tokenValidator).validate(PAYMENT_REQUEST.userId(), USER_TOKEN, null);
        verify(paymentConverter).convertToEntity(PAYMENT_REQUEST);
        verify(paymentService).pay(payment);
        verify(paymentConverter).convertToDTO(payment);
        verify(journalService).save(any(Journal.class));
    }

    @Test
    void shouldReturnBadRequestWithErrorCodeWhenPaymentIsRejected() throws Exception {
        Payment payment = Payment.builder().paymentTransactionId(PAYMENT_REQUEST.paymentTransactionId()).build();
        PaymentException limitExceeded = new PaymentException(PaymentError.CARD_LIMIT_EXCEEDS,
                                                              PAYMENT_REQUEST.paymentTransactionId());
        when(paymentConverter.convertToEntity(PAYMENT_REQUEST)).thenReturn(payment);
        when(paymentService.pay(payment)).thenThrow(limitExceeded);
        String expectedBody = ContractJson.read("pay-rejected.json");

        MockHttpServletResponse response = performPay(ContractJson.read("pay-request.json"));

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(tokenValidator).validate(PAYMENT_REQUEST.userId(), USER_TOKEN, null);
        verify(paymentConverter).convertToEntity(PAYMENT_REQUEST);
        verify(paymentService).pay(payment);
        verify(journalService).save(any(Journal.class));
    }

    @Test
    void shouldLeaveExceptionUnhandledWhenUserIdIsMissing() throws Exception {
        // characterizes current behavior, known defect: the advice fails on the missing transaction id, so the error escapes
        String requestWithoutUserId = ContractJson.read("pay-request.json").replace("\"userId\": 1000,", "");

        ServletException exception = assertThrows(ServletException.class, () -> performPay(requestWithoutUserId));

        assertInstanceOf(PaymentException.class, exception.getCause());
        verifyNoInteractions(tokenValidator, paymentConverter, paymentService, journalService);
    }

    @Test
    void shouldReturnServerErrorWhenTokenIsRejected() throws Exception {
        // characterizes current behavior, known defect: a rejected token answers 500 instead of error code 10050 or 10051
        TokenException missingToken = new TokenException(TokenError.EMPTY);
        doThrow(missingToken).when(tokenValidator).validate(any(), isNull(), isNull());
        String expectedBody = ContractJson.read("server-error.json");

        MockHttpServletResponse response = mockMvc.perform(post(PAY_PATH)
                                                               .contentType(MediaType.APPLICATION_JSON)
                                                               .content(ContractJson.read("pay-request.json")))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), response.getStatus());
        ContractJson.assertMatchesIgnoringErrorId(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(tokenValidator).validate(PAYMENT_REQUEST.userId(), null, null);
        verifyNoInteractions(paymentConverter, paymentService);
    }

    private MockHttpServletResponse performPay(String requestBody) throws Exception {
        return mockMvc.perform(post(PAY_PATH)
                                   .header(USER_TOKEN_HEADER, USER_TOKEN)
                                   .contentType(MediaType.APPLICATION_JSON)
                                   .content(requestBody))
                      .andReturn().getResponse();
    }
}
