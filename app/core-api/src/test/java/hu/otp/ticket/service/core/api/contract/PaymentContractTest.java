package hu.otp.ticket.service.core.api.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import hu.otp.ticket.service.core.api.exception.TokenError;
import hu.otp.ticket.service.core.api.exception.TokenException;
import hu.otp.ticket.service.core.api.model.Payment;
import hu.otp.ticket.service.core.api.model.PaymentStatus;
import hu.otp.ticket.service.core.api.payment.PaymentController;
import hu.otp.ticket.service.core.api.payment.PaymentConverter;
import hu.otp.ticket.service.core.api.payment.PaymentService;
import hu.otp.ticket.service.core.api.payment.PaymentStatusService;
import hu.otp.ticket.service.core.api.payment.exception.PaymentError;
import hu.otp.ticket.service.core.api.payment.exception.PaymentException;
import hu.otp.ticket.service.core.api.payment.exception.PaymentStatusConflictException;
import hu.otp.ticket.service.core.api.payment.model.PaymentRequestDTO;
import hu.otp.ticket.service.core.api.payment.model.PaymentResponseDTO;
import hu.otp.ticket.service.core.api.payment.model.PaymentStatusDTO;
import hu.otp.ticket.service.core.api.tokenvalidation.validator.UserTokenValidator;
import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.model.Currency;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(controllers = PaymentController.class)
class PaymentContractTest {

    private static final String PAY_PATH = "/pay";

    private static final String USER_TOKEN_HEADER = "x-user-token";

    private static final String TRANSACTION_ID = "tx-0001";

    private static final String USER_TOKEN =
            "dGVzenQuYWxhZGFyQG90cG1vYmlsLmNvbSYxMDAwJkY2N0My"
            + "QkNCRkNGQTMwRkNDQjM2RjcyRENBMjJBODE3";

    private static final PaymentRequestDTO PAYMENT_REQUEST = PaymentRequestDTO.builder()
                                                                              .userId(1000L)
                                                                              .cardId("C0001")
                                                                              .amount(new BigDecimal("1000"))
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
    private PaymentStatusService paymentStatusService;

    @MockitoBean
    private JournalService journalService;

    @Test
    void shouldReturnSuccessWhenPaymentIsApproved() throws Exception {
        Payment payment = Payment.builder().paymentTransactionId(PAYMENT_REQUEST.paymentTransactionId()).build();
        PaymentResponseDTO approvedResponse = PaymentResponseDTO.builder()
                                                                .success(true)
                                                                .paymentTransactionId(PAYMENT_REQUEST.paymentTransactionId())
                                                                .build();
        when(paymentService.pay(PAYMENT_REQUEST)).thenReturn(payment);
        when(paymentConverter.convertToDTO(payment)).thenReturn(approvedResponse);
        String expectedBody = ContractJson.read("pay-success.json");

        MockHttpServletResponse response = performPay(ContractJson.read("pay-request.json"));

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(tokenValidator).validate(PAYMENT_REQUEST.userId(), USER_TOKEN, null);
        verify(paymentService).pay(PAYMENT_REQUEST);
        verify(paymentConverter).convertToDTO(payment);
        verify(journalService).save(any(Journal.class));
    }

    @Test
    void shouldReturnBadRequestWithErrorCodeWhenPaymentIsRejected() throws Exception {
        PaymentException limitExceeded = new PaymentException(PaymentError.CARD_LIMIT_EXCEEDS,
                                                              PAYMENT_REQUEST.paymentTransactionId());
        when(paymentService.pay(PAYMENT_REQUEST)).thenThrow(limitExceeded);
        String expectedBody = ContractJson.read("pay-rejected.json");

        MockHttpServletResponse response = performPay(ContractJson.read("pay-request.json"));

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(tokenValidator).validate(PAYMENT_REQUEST.userId(), USER_TOKEN, null);
        verify(paymentService).pay(PAYMENT_REQUEST);
        verify(journalService).save(any(Journal.class));
    }

    @ParameterizedTest
    @CsvSource({"PAYMENT_VOIDED, pay-voided.json", "PAYMENT_REFUNDED, pay-refunded.json",
                "PAYMENT_IN_PROGRESS, pay-in-progress.json", "CARD_PAYMENT_IN_PROGRESS, pay-card-payment-in-progress.json"})
    void shouldReturnConflictWithErrorCodeWhenTransactionCannotBePaid(PaymentError error, String contract) throws Exception {
        when(paymentService.pay(PAYMENT_REQUEST))
                .thenThrow(new PaymentException(error, PAYMENT_REQUEST.paymentTransactionId()));

        MockHttpServletResponse response = performPay(ContractJson.read("pay-request.json"));

        assertEquals(HttpStatus.CONFLICT.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read(contract), response.getContentAsString(StandardCharsets.UTF_8));
        verify(journalService).save(any(Journal.class));
    }

    @ParameterizedTest
    @CsvSource({"PAID, , payment-status-paid.json", "REJECTED, 10101, payment-status-rejected.json",
                "IN_PROGRESS, , payment-status-in-progress.json", "NOT_FOUND, , payment-status-not-found.json"})
    void shouldReturnPaymentStatusWhenStatusIsQueried(PaymentStatus status, Integer errorCode, String contract)
            throws Exception {
        when(paymentStatusService.getStatus(TRANSACTION_ID)).thenReturn(statusOf(status, errorCode));

        MockHttpServletResponse response = mockMvc.perform(get(PAY_PATH + "/" + TRANSACTION_ID)).andReturn().getResponse();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read(contract), response.getContentAsString(StandardCharsets.UTF_8));
        verifyNoInteractions(tokenValidator, paymentService);
    }

    @Test
    void shouldReturnVoidedWhenTransactionIsVoided() throws Exception {
        when(paymentStatusService.voidPayment(TRANSACTION_ID)).thenReturn(statusOf(PaymentStatus.VOIDED, null));

        MockHttpServletResponse response = postTo("/void");

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read("void-voided.json"), response.getContentAsString(StandardCharsets.UTF_8));
    }

    @ParameterizedTest
    @CsvSource({"PAID, , void-conflict-paid.json", "IN_PROGRESS, 10109, void-conflict-in-progress.json"})
    void shouldReturnConflictWhenTransactionCannotBeVoided(PaymentStatus status, Integer errorCode, String contract)
            throws Exception {
        when(paymentStatusService.voidPayment(TRANSACTION_ID))
                .thenThrow(new PaymentStatusConflictException(statusOf(status, errorCode)));

        MockHttpServletResponse response = postTo("/void");

        assertEquals(HttpStatus.CONFLICT.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read(contract), response.getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void shouldReturnRefundedWhenPaymentIsRefunded() throws Exception {
        when(paymentStatusService.refund(TRANSACTION_ID)).thenReturn(statusOf(PaymentStatus.REFUNDED, null));

        MockHttpServletResponse response = postTo("/refund");

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read("refund-refunded.json"),
                                   response.getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void shouldReturnConflictWhenPaymentCannotBeRefunded() throws Exception {
        when(paymentStatusService.refund(TRANSACTION_ID))
                .thenThrow(new PaymentStatusConflictException(statusOf(PaymentStatus.NOT_FOUND, null)));

        MockHttpServletResponse response = postTo("/refund");

        assertEquals(HttpStatus.CONFLICT.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read("refund-conflict-not-found.json"),
                                   response.getContentAsString(StandardCharsets.UTF_8));
    }

    private MockHttpServletResponse postTo(String action) throws Exception {
        return mockMvc.perform(post(PAY_PATH + "/" + TRANSACTION_ID + action)).andReturn().getResponse();
    }

    private static PaymentStatusDTO statusOf(PaymentStatus status, Integer errorCode) {
        return new PaymentStatusDTO(status, errorCode, TRANSACTION_ID);
    }

    @Test
    void shouldReturnBadRequestWithTransactionIdWhenUserIdIsMissing() throws Exception {
        String requestWithoutUserId = ContractJson.read("pay-request.json").replace("\"userId\": 1000,", "");

        MockHttpServletResponse response = performPay(requestWithoutUserId);

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read("pay-invalid-parameters.json"),
                                   response.getContentAsString(StandardCharsets.UTF_8));
        verify(journalService).save(any(Journal.class));
        verifyNoInteractions(tokenValidator, paymentConverter, paymentService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"amount\": 0", "\"amount\": -5", "\"amount\": null", "\"amount\": 0.001",
                            "\"amount\": 10000000000000", "\"currency\": null",
                            "\"cardId\": \" \"", "\"paymentTransactionId\": \"\""})
    void shouldReturnBadRequestWhenParameterIsInvalid(String invalidField) throws Exception {
        String field = invalidField.substring(0, invalidField.indexOf(':'));
        String request = ContractJson.read("pay-request.json").replaceAll(field + ": [^,\n]*", invalidField);

        MockHttpServletResponse response = performPay(request);

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
        assertTrue(response.getContentAsString(StandardCharsets.UTF_8).contains("\"errorCode\":10104"));
        verifyNoInteractions(tokenValidator, paymentConverter, paymentService);
    }

    @Test
    void shouldPassFractionalAmountUnchangedWhenItFitsTheCurrencyScale() throws Exception {
        String request = ContractJson.read("pay-request.json").replace("\"amount\": 1000,", "\"amount\": 1000.50,");
        when(paymentService.pay(any(PaymentRequestDTO.class))).thenReturn(Payment.builder().build());
        when(paymentConverter.convertToDTO(any(Payment.class))).thenReturn(PaymentResponseDTO.builder().success(true).build());

        MockHttpServletResponse response = performPay(request);

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ArgumentCaptor<PaymentRequestDTO> sent = ArgumentCaptor.forClass(PaymentRequestDTO.class);
        verify(paymentService).pay(sent.capture());
        assertEquals(0, new BigDecimal("1000.5").compareTo(sent.getValue().amount()));
    }

    @Test
    void shouldReturnBadRequestWithoutTransactionIdWhenTransactionIdIsMissing() throws Exception {
        String request = ContractJson.read("pay-request.json").replaceAll(",\\s*\"paymentTransactionId\".*", "");

        MockHttpServletResponse response = performPay(request);

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read("pay-invalid-parameters-no-transaction.json"),
                                   response.getContentAsString(StandardCharsets.UTF_8));
        verifyNoInteractions(tokenValidator, paymentConverter, paymentService);
    }

    @Test
    void shouldReturnUnauthorizedWithTokenMissingCodeWhenTokenIsMissing() throws Exception {
        doThrow(new TokenException(TokenError.EMPTY)).when(tokenValidator).validate(any(), isNull(), isNull());

        MockHttpServletResponse response = mockMvc.perform(post(PAY_PATH)
                                                               .contentType(MediaType.APPLICATION_JSON)
                                                               .content(ContractJson.read("pay-request.json")))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read("pay-token-missing.json"),
                                   response.getContentAsString(StandardCharsets.UTF_8));
        verify(tokenValidator).validate(PAYMENT_REQUEST.userId(), null, null);
        verifyNoInteractions(paymentConverter, paymentService);
    }

    @Test
    void shouldReturnUnauthorizedWithTokenInvalidCodeWhenTokenIsRejected() throws Exception {
        doThrow(new TokenException(TokenError.EXPIRED_OR_INVALID)).when(tokenValidator).validate(any(), any(), isNull());

        MockHttpServletResponse response = performPay(ContractJson.read("pay-request.json"));

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read("pay-token-invalid.json"),
                                   response.getContentAsString(StandardCharsets.UTF_8));
        verifyNoInteractions(paymentConverter, paymentService);
    }

    @Test
    void shouldReturnServerErrorWhenUnexpectedExceptionOccurs() throws Exception {
        when(paymentService.pay(PAYMENT_REQUEST)).thenThrow(new IllegalStateException("boom"));

        MockHttpServletResponse response = performPay(ContractJson.read("pay-request.json"));

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), response.getStatus());
        ContractJson.assertMatchesIgnoringErrorId(ContractJson.read("server-error.json"),
                                                  response.getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void shouldTreatNonLowerCaseTokenHeaderAsMissing() throws Exception {
        doThrow(new TokenException(TokenError.EMPTY)).when(tokenValidator).validate(any(), isNull(), isNull());

        MockHttpServletResponse response = performPay(ContractJson.read("pay-request.json"), "X-User-Token");

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read("pay-token-missing.json"),
                                   response.getContentAsString(StandardCharsets.UTF_8));
        verify(tokenValidator).validate(PAYMENT_REQUEST.userId(), null, null);
        verifyNoInteractions(paymentConverter, paymentService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"x-user-token", "X-User-Token"})
    void shouldRejectRepeatedTokenHeaderAsInvalid(String secondHeader) throws Exception {
        MockHttpServletResponse response = performPay(ContractJson.read("pay-request.json"), USER_TOKEN_HEADER, secondHeader);

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read("pay-token-invalid.json"),
                                   response.getContentAsString(StandardCharsets.UTF_8));
        verifyNoInteractions(tokenValidator, paymentConverter, paymentService);
    }

    private MockHttpServletResponse performPay(String requestBody) throws Exception {
        return performPay(requestBody, USER_TOKEN_HEADER);
    }

    private MockHttpServletResponse performPay(String requestBody, String... tokenHeaders) throws Exception {
        MockHttpServletRequestBuilder request = post(PAY_PATH).contentType(MediaType.APPLICATION_JSON).content(requestBody);
        for (String tokenHeader : tokenHeaders) {
            request.header(tokenHeader, USER_TOKEN);
        }
        return mockMvc.perform(request).andReturn().getResponse();
    }
}
