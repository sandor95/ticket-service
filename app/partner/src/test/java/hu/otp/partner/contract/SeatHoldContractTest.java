package hu.otp.partner.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;

import hu.otp.partner.hold.SeatHoldController;
import hu.otp.partner.hold.SeatHoldService;
import hu.otp.partner.hold.model.TicketRequest;
import hu.otp.partner.hold.model.TicketStatus;
import hu.otp.partner.hold.model.TicketStatusDTO;
import hu.otp.partner.reservation.ReservationValidator;
import hu.otp.partner.reservation.exception.ReservationError;
import hu.otp.partner.reservation.exception.ReservationException;
import hu.otp.partner.security.ApiKeyFilter;
import hu.otp.partner.security.PartnerProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(controllers = SeatHoldController.class)
@EnableConfigurationProperties(PartnerProperties.class)
@Import({ReservationValidator.class, ApiKeyFilter.class})
class SeatHoldContractTest {

    private static final String INVALID = "seat-request-invalid.json";

    private static final String TRANSACTION_HEADER = "x-transaction-id";

    private static final String TX = "4f8e6a52-0f7e-4a8a-9a43-5d1c2b7e9f10";

    private static final TicketRequest REQUEST = new TicketRequest(2L, "S1", ContractHeaders.CALLER, TX);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SeatHoldService seatHoldService;

    @Test
    void shouldAnswerHeldWithExpiryWhenSeatIsHeld() throws Exception {
        when(seatHoldService.hold(REQUEST)).thenReturn(TicketStatusDTO.held(1_796_293_800_000L));

        assertAnswer(perform(operation("hold", "s1")), 200, "hold-held.json");
    }

    @Test
    void shouldAnswerSoldWhenHoldFindsTheSaleOfThisTransaction() throws Exception {
        when(seatHoldService.hold(REQUEST)).thenReturn(TicketStatusDTO.sold(900L));

        assertAnswer(perform(operation("hold", "S1")), 200, "hold-sold.json");
    }

    @ParameterizedTest
    @EnumSource(value = ReservationError.class, names = "SOLD_SEAT_NOT_CANCELLABLE", mode = EnumSource.Mode.EXCLUDE)
    void shouldAnswerUnprocessableEntityWhenHoldOrConfirmIsRejected(ReservationError error) throws Exception {
        when(seatHoldService.hold(REQUEST)).thenThrow(new ReservationException(error));
        when(seatHoldService.confirm(REQUEST)).thenThrow(new ReservationException(error));
        String contract = "seat-rejected-" + error.errorCode + ".json";

        assertAnswer(perform(operation("hold", "S1")), 422, contract);
        assertAnswer(perform(operation("confirm", "S1")), 422, contract);
    }

    @Test
    void shouldAnswerUnprocessableEntityWithoutCallingTheServiceWhenEventIdIsNotNumeric() throws Exception {
        assertAnswer(perform(post("/hold/event/{eventId}/seat/{seatCode}", "abc", "S1").headers(headers(TX))), 422,
                     "seat-rejected-90001.json");
        verifyNoInteractions(seatHoldService);
    }

    @Test
    void shouldAnswerSoldWhenConfirmed() throws Exception {
        when(seatHoldService.confirm(REQUEST)).thenReturn(TicketStatusDTO.sold(4242L));

        assertAnswer(perform(operation("confirm", "S1")), 200, "confirm-sold.json");
    }

    @Test
    void shouldAnswerFreeWhenOwnHoldIsCancelled() throws Exception {
        when(seatHoldService.cancel(REQUEST, "payment rejected 10101")).thenReturn(TicketStatusDTO.of(TicketStatus.FREE));

        assertAnswer(perform(cancel("{\"reason\":\"payment rejected 10101\"}")), 200, "cancel-free.json");
    }

    @Test
    void shouldAnswerNothingToCancelWhenNothingBelongsToThisTransaction() throws Exception {
        when(seatHoldService.cancel(REQUEST, "hold outcome unknown"))
                .thenReturn(TicketStatusDTO.of(TicketStatus.NOTHING_TO_CANCEL));

        assertAnswer(perform(cancel("{\"reason\":\"hold outcome unknown\"}")), 200, "cancel-nothing-to-cancel.json");
    }

    @Test
    void shouldAnswerConflictWhenCancelFindsTheSaleOfThisTransaction() throws Exception {
        when(seatHoldService.cancel(REQUEST, "payment voided"))
                .thenThrow(new ReservationException(ReservationError.SOLD_SEAT_NOT_CANCELLABLE));

        assertAnswer(perform(cancel("{\"reason\":\"payment voided\"}")), 409, "cancel-rejected-90011.json");
    }

    @Test
    void shouldAnswerBadRequestWhenReasonIsMissingOrTooLong() throws Exception {
        assertAnswer(perform(cancel("{}")), 400, INVALID);
        assertAnswer(perform(cancel("{\"reason\":\" \"}")), 400, INVALID);
        assertAnswer(perform(cancel("{\"reason\":\"" + "r".repeat(256) + "\"}")), 400, INVALID);
        verifyNoInteractions(seatHoldService);
    }

    @Test
    void shouldAnswerBadRequestWhenTransactionIdIsMissing() throws Exception {
        MockHttpServletRequestBuilder request = post("/hold/event/{eventId}/seat/{seatCode}", 2L, "S1")
                .headers(ContractHeaders.valid());

        assertAnswer(perform(request), 400, INVALID);
        verifyNoInteractions(seatHoldService);
    }

    @Test
    void shouldAnswerBadRequestWhenTransactionIdIsBlankOrTooLong() throws Exception {
        MockHttpServletRequestBuilder blank = post("/hold/event/{eventId}/seat/{seatCode}", 2L, "S1").headers(headers(" "));
        MockHttpServletRequestBuilder tooLong = post("/hold/event/{eventId}/seat/{seatCode}", 2L, "S1")
                .headers(headers("t".repeat(65)));

        assertAnswer(perform(blank), 400, INVALID);
        assertAnswer(perform(tooLong), 400, INVALID);
        verifyNoInteractions(seatHoldService);
    }

    @Test
    void shouldAnswerUnauthorizedWithoutCredentials() throws Exception {
        MockHttpServletRequestBuilder request = post("/confirm/event/{eventId}/seat/{seatCode}", 2L, "S1")
                .header(TRANSACTION_HEADER, TX);

        assertAnswer(perform(request), 401, "unauthorized.json");
        verifyNoInteractions(seatHoldService);
    }

    @Test
    void shouldAnswerServerErrorWhenOperationFailsUnexpectedly() throws Exception {
        when(seatHoldService.confirm(any())).thenThrow(new IllegalStateException("boom"));

        MockHttpServletResponse response = perform(operation("confirm", "S1"));

        assertEquals(500, response.getStatus());
        ContractJson.assertMatchesIgnoringErrorId(ContractJson.read("server-error.json"),
                                                  response.getContentAsString(StandardCharsets.UTF_8));
    }

    private MockHttpServletRequestBuilder operation(String operation, String seatCode) {
        return post("/" + operation + "/event/{eventId}/seat/{seatCode}", 2L, seatCode).headers(headers(TX));
    }

    private MockHttpServletRequestBuilder cancel(String body) {
        return post("/cancel/event/{eventId}/seat/{seatCode}", 2L, "S1").headers(headers(TX))
                                                                        .contentType(MediaType.APPLICATION_JSON)
                                                                        .content(body);
    }

    private static HttpHeaders headers(String transactionId) {
        HttpHeaders headers = ContractHeaders.valid();
        headers.add(TRANSACTION_HEADER, transactionId);
        return headers;
    }

    private MockHttpServletResponse perform(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request).andReturn().getResponse();
    }

    private static void assertAnswer(MockHttpServletResponse response, int status, String contract) throws Exception {
        assertEquals(status, response.getStatus());
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        if (INVALID.equals(contract)) {
            ContractJson.assertMatchesIgnoringErrorId(ContractJson.read(contract), body);
        } else {
            ContractJson.assertMatches(ContractJson.read(contract), body);
        }
    }
}
