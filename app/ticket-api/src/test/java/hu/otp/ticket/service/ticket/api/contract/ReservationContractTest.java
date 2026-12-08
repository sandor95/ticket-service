package hu.otp.ticket.service.ticket.api.contract;

import static hu.otp.ticket.service.Const.BUDAPEST_ZONE_ID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;

import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.ticket.api.common.CommonService;
import hu.otp.ticket.service.ticket.api.exception.CoreUnavailableException;
import hu.otp.ticket.service.ticket.api.exception.InvalidUserException;
import hu.otp.ticket.service.ticket.api.exception.TicketApiExceptionHandler;
import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.model.ReservationStatus;
import hu.otp.ticket.service.ticket.api.reservation.ReservationController;
import hu.otp.ticket.service.ticket.api.reservation.ReservationMapperImpl;
import hu.otp.ticket.service.ticket.api.reservation.ReservationService;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationException;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationExceptionHandler;
import hu.otp.ticket.service.ticket.api.reservation.model.ReservationDTO;
import hu.otp.ticket.service.util.Util;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest
class ReservationContractTest {

    private static final String RESERVE_PATH = "/reserve/event/@{eventId}/seat/@{seatCode}";

    private static final String USER_TOKEN_HEADER = "x-user-token";

    private static final Long USER_ID = 1000L;

    private static final String USER_TOKEN = "user-token-of-1000";

    private static final String CARD_ID = "C0001";

    private static final Long EVENT_ID = 1L;

    private static final String SEAT_CODE = "S2";

    private static final String TRANSACTION_ID = "tx-0001";

    private static final String EVENT_NAME = "Szilveszteri zártkörű rendezvény";

    private static final ZonedDateTime EVENT_START = ZonedDateTime.of(LocalDateTime.of(2026, 12, 31, 20, 0), BUDAPEST_ZONE_ID);

    private static final ZonedDateTime NOW = ZonedDateTime.of(LocalDateTime.of(2026, 11, 26, 12, 0), BUDAPEST_ZONE_ID);

    @SpringBootConfiguration
    @Import({ReservationController.class, ReservationMapperImpl.class, TicketApiExceptionHandler.class,
             ReservationExceptionHandler.class})
    static class SliceConfiguration {
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CommonService commonService;

    @MockitoBean
    private ReservationService reservationService;

    @MockitoBean
    private JournalService journalService;

    @Test
    void shouldReturnReservationDetailsWhenSeatIsReserved() throws Exception {
        stubReserveReturningNewReservation();
        String expectedBody = ContractJson.read("reserve-success.json");

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(commonService).validatePurchaseToken(USER_ID, USER_TOKEN);
        verify(reservationService).checkSeatAvailable(any(ReservationDTO.class));
        verify(reservationService).reserve(any(ReservationDTO.class));
        ArgumentCaptor<Journal> journal = ArgumentCaptor.forClass(Journal.class);
        verify(journalService).save(journal.capture());
        assertFalse(journal.getValue().getContent().contains(USER_TOKEN));
    }

    private void stubReserveReturningNewReservation() throws Exception {
        Reservation reservation = Reservation.builder()
                                             .eventId(EVENT_ID)
                                             .seatCode(SEAT_CODE)
                                             .userId(USER_ID)
                                             .transactionId(TRANSACTION_ID)
                                             .eventName(EVENT_NAME)
                                             .eventStart(EVENT_START.toInstant())
                                             .eventEnd(EVENT_START.plusHours(2).toInstant())
                                             .status(ReservationStatus.CONFIRMED)
                                             .build();
        when(reservationService.reserve(any(ReservationDTO.class))).thenReturn(reservation);
    }

    @Test
    void shouldReturnBadRequestWithErrorCodeWhenSeatIsAlreadyReserved() throws Exception {
        doThrow(new ReservationException(ReservationError.SEAT_RESERVED, TRANSACTION_ID))
                .when(reservationService).checkSeatAvailable(any(ReservationDTO.class));
        String expectedBody = ContractJson.read("reserve-rejected.json");

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(commonService).validatePurchaseToken(USER_ID, USER_TOKEN);
        verify(reservationService).checkSeatAvailable(any(ReservationDTO.class));
        verifyNoInteractions(journalService);
    }

    @Test
    void shouldReturnBadRequestWithErrorCodeWhenCardBelongsToAnotherUser() throws Exception {
        doThrow(new ReservationException(ReservationError.CARD_NOT_OWNED, TRANSACTION_ID))
                .when(reservationService).reserve(any(ReservationDTO.class));
        String expectedBody = ContractJson.read("reserve-rejected-card-not-owned.json");

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(reservationService).reserve(any(ReservationDTO.class));
        verifyNoInteractions(journalService);
    }

    @Test
    void shouldReturnServiceUnavailableWithErrorCodeWhenPartnerIsNotAvailable() throws Exception {
        doThrow(new ReservationException(ReservationError.PARTNER_NOT_AVAILABLE, TRANSACTION_ID))
                .when(reservationService).checkSeatAvailable(any(ReservationDTO.class));
        String expectedBody = ContractJson.read("reserve-partner-unavailable.json");

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(reservationService).checkSeatAvailable(any(ReservationDTO.class));
        verifyNoInteractions(journalService);
    }

    @Test
    void shouldReturnUnauthorizedWithInvalidTokenCodeWhenUserIsInvalid() throws Exception {
        doThrow(new InvalidUserException(ReservationError.TOKEN_INVALID))
                .when(commonService).validatePurchaseToken(USER_ID, USER_TOKEN);
        String expectedBody = ContractJson.read("reserve-unauthorized-10051.json");

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(commonService).validatePurchaseToken(USER_ID, USER_TOKEN);
        verifyNoInteractions(reservationService, journalService);
    }

    @Test
    void shouldReturnUnauthorizedWithMissingTokenCodeWhenTokenIsMissing() throws Exception {
        doThrow(new InvalidUserException(ReservationError.TOKEN_MISSING))
                .when(commonService).validatePurchaseToken(USER_ID, USER_TOKEN);
        String expectedBody = ContractJson.read("reserve-unauthorized-10050.json");

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void shouldReturnUnauthorizedWhenCoreRejectsTheTokenAtPayment() throws Exception {
        doThrow(new ReservationException(ReservationError.TOKEN_INVALID, TRANSACTION_ID))
                .when(reservationService).reserve(any(ReservationDTO.class));
        String expectedBody = ContractJson.read("reserve-unauthorized-at-payment.json");

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verifyNoInteractions(journalService);
    }

    @Test
    void shouldReturnServerErrorWithUnknownCodeWhenPartnerRefusesTheApiKey() throws Exception {
        doThrow(new ReservationException(ReservationError.PARTNER_UNAUTHORIZED, TRANSACTION_ID))
                .when(reservationService).checkSeatAvailable(any(ReservationDTO.class));
        String expectedBody = ContractJson.read("reserve-partner-unauthorized.json");

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verifyNoInteractions(journalService);
    }

    @Test
    void shouldReturnServerErrorWhenAnUnexpectedErrorOccurs() throws Exception {
        doThrow(new IllegalStateException("unexpected")).when(reservationService).checkSeatAvailable(any(ReservationDTO.class));
        String expectedBody = ContractJson.read("server-error.json");

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), response.getStatus());
        ContractJson.assertMatchesIgnoringErrorId(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verifyNoInteractions(journalService);
    }

    @Test
    void shouldReturnAcceptedWithPendingCodeWhenTheOutcomeIsNotKnownYet() throws Exception {
        assertReserveFailure(new ReservationException(ReservationError.OUTCOME_PENDING, TRANSACTION_ID),
                             HttpStatus.ACCEPTED, "reserve-pending.json");
    }

    @Test
    void shouldReturnConflictWithoutTransactionIdWhenAnotherPurchaseOfTheUserRuns() throws Exception {
        assertReserveFailure(new ReservationException(ReservationError.PURCHASE_IN_PROGRESS, null),
                             HttpStatus.CONFLICT, "reserve-purchase-in-progress.json");
    }

    @Test
    void shouldReturnConflictWhenCoreReportsCardPaymentInProgress() throws Exception {
        assertReserveFailure(new ReservationException(ReservationError.CARD_PAYMENT_IN_PROGRESS, TRANSACTION_ID),
                             HttpStatus.CONFLICT, "reserve-card-payment-in-progress.json");
    }

    @Test
    void shouldReturnServiceUnavailableWithoutTransactionIdWhenTheTokenCheckHasNoAnswer() throws Exception {
        doThrow(new CoreUnavailableException()).when(commonService).validatePurchaseToken(USER_ID, USER_TOKEN);
        String expectedBody = ContractJson.read("reserve-core-unavailable.json");

        MockHttpServletResponse response = performReservation();

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verifyNoInteractions(reservationService, journalService);
    }

    private void assertReserveFailure(ReservationException failure, HttpStatus status, String contractFile) throws Exception {
        doThrow(failure).when(reservationService).reserve(any(ReservationDTO.class));
        String expectedBody = ContractJson.read(contractFile);

        MockHttpServletResponse response = performReservation();

        assertEquals(status.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verifyNoInteractions(journalService);
    }

    @Test
    void shouldTreatNonLowerCaseTokenHeaderAsMissing() throws Exception {
        doThrow(new InvalidUserException(ReservationError.TOKEN_MISSING))
                .when(commonService).validatePurchaseToken(USER_ID, null);

        MockHttpServletResponse response = performReservation("X-User-Token");

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read("reserve-unauthorized-10050.json"),
                                   response.getContentAsString(StandardCharsets.UTF_8));
        verify(commonService).validatePurchaseToken(USER_ID, null);
        verifyNoInteractions(reservationService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"x-user-token", "X-User-Token"})
    void shouldRejectRepeatedTokenHeaderAsInvalid(String secondHeader) throws Exception {
        doThrow(new InvalidUserException(ReservationError.TOKEN_INVALID)).when(commonService).rejectRepeatedToken(USER_ID);

        MockHttpServletResponse response = performReservation(USER_TOKEN_HEADER, secondHeader);

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read("reserve-unauthorized-10051.json"),
                                   response.getContentAsString(StandardCharsets.UTF_8));
        verify(commonService).rejectRepeatedToken(USER_ID);
        verifyNoMoreInteractions(commonService);
        verifyNoInteractions(reservationService, journalService);
    }

    private MockHttpServletResponse performReservation() throws Exception {
        return performReservation(USER_TOKEN_HEADER);
    }

    private MockHttpServletResponse performReservation(String... tokenHeaders) throws Exception {
        MockHttpServletRequestBuilder request = post(RESERVE_PATH, EVENT_ID, SEAT_CODE).param("userid", USER_ID.toString())
                                                                                     .param("cardid", CARD_ID);
        for (String tokenHeader : tokenHeaders) {
            request.header(tokenHeader, USER_TOKEN);
        }
        try (MockedStatic<Util> util = mockStatic(Util.class)) {
            util.when(Util::randomUuid).thenReturn(TRANSACTION_ID);
            util.when(Util::sysdate).thenReturn(NOW);
            return mockMvc.perform(request).andReturn().getResponse();
        }
    }
}
