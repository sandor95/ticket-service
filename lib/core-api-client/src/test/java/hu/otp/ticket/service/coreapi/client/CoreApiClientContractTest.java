package hu.otp.ticket.service.coreapi.client;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import hu.otp.ticket.service.core.api.client.ApiClient;
import hu.otp.ticket.service.core.api.client.model.PaymentRequestDTO;
import hu.otp.ticket.service.core.api.client.model.PaymentResponseDTO;
import hu.otp.ticket.service.core.api.client.model.PaymentStatusDTO;
import hu.otp.ticket.service.core.api.client.model.TokenValidationResultDTO;
import hu.otp.trace.TraceIds;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.HttpClientErrorException;

class CoreApiClientContractTest {

    private static final Path PROVIDER_CONTRACTS = Path.of("../../app/core-api/src/test/resources/contract/core");

    private static final String USER_TOKEN_HEADER = "x-user-token";

    private static final String USER_TOKEN = "user-token-of-1000";

    private static final Long USER_ID = 1000L;

    @RegisterExtension
    static WireMockExtension core = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private CoreApiClient client;

    @BeforeEach
    void setUp() {
        ApiClient apiClient = new CoreApiClientConfiguration().coreApiConfigClient(core.baseUrl(), Duration.ofSeconds(10),
                                                                                     Duration.ofSeconds(30));
        client = new CoreApiClient(apiClient);
    }

    @Test
    void shouldMapSuccessWhenCoreAcceptsTheToken() throws IOException {
        core.stubFor(post("/token/validate/1000").willReturn(json(200, "token-valid.json")));

        TokenValidationResultDTO result = client.validateToken(USER_ID, USER_TOKEN);

        assertEquals("SUCCESS", result.getResult());
        assertNull(result.getErrorCode());
        core.verify(postRequestedFor(urlPathEqualTo("/token/validate/1000")).withHeader(USER_TOKEN_HEADER, equalTo(USER_TOKEN)));
    }

    @Test
    void shouldMapErrorCodeWhenCoreRejectsTheToken() throws IOException {
        core.stubFor(post("/token/validate/1000").willReturn(json(200, "token-invalid.json")));

        TokenValidationResultDTO result = client.validateToken(USER_ID, USER_TOKEN);

        assertEquals("FAILURE", result.getResult());
        assertEquals(10051, result.getErrorCode());
    }

    @Test
    void shouldSendPaymentRequestAndMapSuccessWhenCoreApprovesThePayment() throws IOException {
        core.stubFor(post("/pay").willReturn(json(200, "pay-success.json")));
        PaymentRequestDTO request = paymentRequest();

        PaymentResponseDTO response = client.pay(request, USER_TOKEN);

        assertTrue(response.getSuccess());
        assertNull(response.getErrorCode());
        assertEquals("tx-0001", response.getPaymentTransactionId());
        core.verify(postRequestedFor(urlPathEqualTo("/pay"))
                        .withHeader(USER_TOKEN_HEADER, equalTo(USER_TOKEN))
                        .withRequestBody(equalToJson(contract("pay-request.json"))));
    }

    @Test
    void shouldSendFractionalAmountExactlyWhenCoreApprovesThePayment() throws IOException {
        core.stubFor(post("/pay").willReturn(json(200, "pay-success.json")));
        PaymentRequestDTO request = paymentRequest();
        request.setAmount(new BigDecimal("1999.50"));

        client.pay(request, USER_TOKEN);

        core.verify(postRequestedFor(urlPathEqualTo("/pay"))
                        .withRequestBody(equalToJson(contract("pay-request.json").replace("\"amount\": 1000,",
                                                                                          "\"amount\": 1999.5,"))));
    }

    @Test
    void shouldThrowClientErrorWithBodyWhenCoreRejectsThePayment() throws IOException {
        core.stubFor(post("/pay").willReturn(json(400, "pay-rejected.json")));
        PaymentRequestDTO request = paymentRequest();

        HttpClientErrorException exception = assertThrows(HttpClientErrorException.class, () -> client.pay(request, USER_TOKEN));

        assertEquals(400, exception.getStatusCode().value());
        assertTrue(exception.getResponseBodyAsString().contains("10101"));
    }

    @Test
    void shouldThrowConflictWithCodeWhenCoreRefusesThePayment() throws IOException {
        core.stubFor(post("/pay").willReturn(json(409, "pay-card-payment-in-progress.json")));
        PaymentRequestDTO request = paymentRequest();

        HttpClientErrorException exception = assertThrows(HttpClientErrorException.class, () -> client.pay(request, USER_TOKEN));

        assertEquals(409, exception.getStatusCode().value());
        assertTrue(exception.getResponseBodyAsString().contains("10110"));
    }

    @Test
    void shouldThrowUnauthorizedWithCodeWhenCoreRejectsTheTokenAtPayment() throws IOException {
        core.stubFor(post("/pay").willReturn(json(401, "pay-token-invalid.json")));
        PaymentRequestDTO request = paymentRequest();

        HttpClientErrorException exception = assertThrows(HttpClientErrorException.class, () -> client.pay(request, USER_TOKEN));

        assertEquals(401, exception.getStatusCode().value());
        assertTrue(exception.getResponseBodyAsString().contains("10051"));
    }

    @Test
    void shouldMapPaymentStatusWhenStatusIsQueried() throws IOException {
        core.stubFor(get("/pay/tx-0001").willReturn(json(200, "payment-status-rejected.json")));

        PaymentStatusDTO status = client.getPaymentStatus("tx-0001");

        assertEquals(PaymentStatusDTO.StatusEnum.REJECTED, status.getStatus());
        assertEquals(10101, status.getErrorCode());
        assertEquals("tx-0001", status.getPaymentTransactionId());
    }

    @Test
    void shouldMapVoidedWhenCoreVoidsTheTransaction() throws IOException {
        core.stubFor(post("/pay/tx-0001/void").willReturn(json(200, "void-voided.json")));

        PaymentStatusDTO status = client.voidPayment("tx-0001");

        assertEquals(PaymentStatusDTO.StatusEnum.VOIDED, status.getStatus());
        assertNull(status.getErrorCode());
    }

    @Test
    void shouldThrowConflictWithStatusWhenTransactionCannotBeVoided() throws IOException {
        core.stubFor(post("/pay/tx-0001/void").willReturn(json(409, "void-conflict-in-progress.json")));

        HttpClientErrorException exception = assertThrows(HttpClientErrorException.class, () -> client.voidPayment("tx-0001"));

        assertEquals(409, exception.getStatusCode().value());
        assertTrue(exception.getResponseBodyAsString().contains("IN_PROGRESS"));
    }

    @Test
    void shouldMapRefundedWhenCoreRefundsThePayment() throws IOException {
        core.stubFor(post("/pay/tx-0001/refund").willReturn(json(200, "refund-refunded.json")));

        PaymentStatusDTO status = client.refundPayment("tx-0001");

        assertEquals(PaymentStatusDTO.StatusEnum.REFUNDED, status.getStatus());
        assertEquals("tx-0001", status.getPaymentTransactionId());
    }

    private static PaymentRequestDTO paymentRequest() {
        PaymentRequestDTO request = new PaymentRequestDTO();
        request.setUserId(USER_ID);
        request.setCardId("C0001");
        request.setAmount(new BigDecimal("1000"));
        request.setCurrency("HUF");
        request.setPaymentTransactionId("tx-0001");
        return request;
    }

    @Test
    void shouldSendCurrentTraceIdOnce() throws IOException {
        core.stubFor(post("/token/validate/1000").willReturn(json(200, "token-valid.json")));
        try (TraceIds.Scope scope = TraceIds.open("client-trace-id")) {
            client.validateToken(USER_ID, USER_TOKEN);
        }

        LoggedRequest sent = core.findAll(postRequestedFor(urlPathEqualTo("/token/validate/1000"))).getFirst();
        assertEquals(List.of("client-trace-id"), sent.header(TraceIds.HEADER).values());
    }

    @Test
    void shouldSendNoTraceIdWithoutCurrentId() throws IOException {
        core.stubFor(post("/token/validate/1000").willReturn(json(200, "token-valid.json")));

        client.validateToken(USER_ID, USER_TOKEN);

        core.verify(postRequestedFor(urlPathEqualTo("/token/validate/1000")).withoutHeader(TraceIds.HEADER));
    }

    private static ResponseDefinitionBuilder json(int status, String contractFile) throws IOException {
        return aResponse().withStatus(status)
                          .withHeader("Content-Type", "application/json")
                          .withBody(contract(contractFile));
    }

    private static String contract(String contractFile) throws IOException {
        return Files.readString(PROVIDER_CONTRACTS.resolve(contractFile), StandardCharsets.UTF_8);
    }
}
