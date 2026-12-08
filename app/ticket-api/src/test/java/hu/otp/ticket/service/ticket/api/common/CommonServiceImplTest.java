package hu.otp.ticket.service.ticket.api.common;

import static hu.otp.ticket.service.ticket.api.TicketApiApplication.APP_NAME;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.time.ZonedDateTime;
import java.util.stream.Stream;

import hu.otp.ticket.service.core.api.client.model.TokenValidationResultDTO;
import hu.otp.ticket.service.coreapi.client.CoreApiClient;
import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalType;
import hu.otp.ticket.service.ticket.api.exception.CoreUnavailableException;
import hu.otp.ticket.service.ticket.api.exception.InvalidUserException;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError;
import hu.otp.ticket.service.util.Util;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.ResourceAccessException;

@ExtendWith(MockitoExtension.class)
class CommonServiceImplTest {

    private static final String SUCCESS_RESULT = "SUCCESS";

    private static final String FAILURE_RESULT = "FAILURE";

    private static final Long USER_ID = 1L;

    private static final String VALID_TOKEN = "validToken";

    private static final String INVALID_TOKEN = "invalidToken";

    private static final Integer ERROR_CODE = 10105;

    private static final Integer MISSING_TOKEN_CODE = 10050;

    @Mock
    private CoreApiClient coreApiClient;

    @Mock
    private JournalService journalService;

    @InjectMocks
    private CommonServiceImpl commonService;


    @Test
    void shouldRunWhenTokenValidationWasSuccessful() {
        TokenValidationResultDTO validationResult = new TokenValidationResultDTO();
        validationResult.setResult(SUCCESS_RESULT);

        when(coreApiClient.validateToken(eq(USER_ID), eq(VALID_TOKEN))).thenReturn(validationResult);

        commonService.validateToken(USER_ID, VALID_TOKEN);

        verify(coreApiClient, times(1)).validateToken(eq(USER_ID), eq(VALID_TOKEN));
        verify(journalService, never()).save(any());
    }

    @Test
    void shouldThrowExceptionWhenTokenValidationFails_ResultFailure() {
        TokenValidationResultDTO validationResult = new TokenValidationResultDTO();
        validationResult.setResult(FAILURE_RESULT);
        validationResult.setErrorCode(ERROR_CODE);
        ZonedDateTime sysdate = ZonedDateTime.now();
        Journal journal = buildJournal(validationResult, sysdate);

        when(coreApiClient.validateToken(eq(USER_ID), eq(INVALID_TOKEN))).thenReturn(validationResult);

        try (MockedStatic<Util> utilities = mockStatic(Util.class)) {
            utilities.when(Util::sysdate).thenReturn(sysdate);

            InvalidUserException exception = assertThrows(InvalidUserException.class,
                    () -> commonService.validateToken(USER_ID, INVALID_TOKEN));
            assertEquals(ReservationError.TOKEN_INVALID, exception.getError());
        }

        verify(coreApiClient, times(1)).validateToken(eq(USER_ID), eq(INVALID_TOKEN));
        verify(journalService).save(eq(journal));
    }

    @Test
    void shouldJournalRepeatedTokenHeaderAsInvalidTokenWithoutCallingCore() {
        TokenValidationResultDTO invalidAnswer = new TokenValidationResultDTO();
        invalidAnswer.setResult(FAILURE_RESULT);
        invalidAnswer.setErrorCode(10051);
        ZonedDateTime sysdate = ZonedDateTime.now();

        try (MockedStatic<Util> utilities = mockStatic(Util.class)) {
            utilities.when(Util::sysdate).thenReturn(sysdate);

            InvalidUserException exception = assertThrows(InvalidUserException.class,
                    () -> commonService.rejectRepeatedToken(USER_ID));
            assertEquals(ReservationError.TOKEN_INVALID, exception.getError());
        }

        verify(journalService).save(eq(buildJournal(invalidAnswer, sysdate)));
        verifyNoInteractions(coreApiClient);
    }

    @Test
    void shouldNotWriteTheTokenToTheJournalWhenTokenValidationFails() {
        TokenValidationResultDTO validationResult = new TokenValidationResultDTO();
        validationResult.setResult(FAILURE_RESULT);
        validationResult.setErrorCode(ERROR_CODE);
        when(coreApiClient.validateToken(eq(USER_ID), eq(INVALID_TOKEN))).thenReturn(validationResult);

        assertThrows(InvalidUserException.class, () -> commonService.validateToken(USER_ID, INVALID_TOKEN));

        ArgumentCaptor<Journal> journal = ArgumentCaptor.forClass(Journal.class);
        verify(journalService).save(journal.capture());
        assertFalse(journal.getValue().getContent().contains(INVALID_TOKEN));
        assertTrue(journal.getValue().getContent().contains(String.valueOf(USER_ID)));
    }

    @Test
    void shouldThrowMissingTokenErrorWhenCoreReportsMissingToken() {
        TokenValidationResultDTO validationResult = new TokenValidationResultDTO();
        validationResult.setResult(FAILURE_RESULT);
        validationResult.setErrorCode(MISSING_TOKEN_CODE);
        when(coreApiClient.validateToken(eq(USER_ID), eq(null))).thenReturn(validationResult);

        InvalidUserException exception = assertThrows(InvalidUserException.class,
                () -> commonService.validateToken(USER_ID, null));

        assertEquals(ReservationError.TOKEN_MISSING, exception.getError());
    }

    @Test
    void shouldThrowInvalidTokenErrorWhenCoreFailsWithoutErrorCode() {
        TokenValidationResultDTO validationResult = new TokenValidationResultDTO();
        validationResult.setResult(FAILURE_RESULT);
        when(coreApiClient.validateToken(eq(USER_ID), eq(INVALID_TOKEN))).thenReturn(validationResult);

        InvalidUserException exception = assertThrows(InvalidUserException.class,
                () -> commonService.validateToken(USER_ID, INVALID_TOKEN));

        assertEquals(ReservationError.TOKEN_INVALID, exception.getError());
    }

    @Test
    void shouldThrowExceptionWhenTokenValidationFails_ResultSuccessWithErrorCode() {
        TokenValidationResultDTO validationResult = new TokenValidationResultDTO();
        validationResult.setResult(SUCCESS_RESULT);
        validationResult.setErrorCode(ERROR_CODE);
        ZonedDateTime sysdate = ZonedDateTime.now();
        Journal journal = buildJournal(validationResult, sysdate);

        when(coreApiClient.validateToken(eq(USER_ID), eq(INVALID_TOKEN))).thenReturn(validationResult);

        try (MockedStatic<Util> utilities = mockStatic(Util.class)) {
            utilities.when(Util::sysdate).thenReturn(sysdate);

            assertThrows(InvalidUserException.class, () -> commonService.validateToken(USER_ID, INVALID_TOKEN));
        }

        verify(coreApiClient, times(1)).validateToken(eq(USER_ID), eq(INVALID_TOKEN));
        verify(journalService).save(eq(journal));
    }

    private static Journal buildJournal(TokenValidationResultDTO validationResult, ZonedDateTime sysdate) {
        String contentSkeleton = "Token validation failed! User id: [%s]\nResult:\n%s";
        String content = String.format(contentSkeleton, USER_ID, validationResult);
        return Journal.builder()
                    .application(APP_NAME)
                    .user(String.valueOf(USER_ID))
                    .type(JournalType.TOKEN_VALIDATION)
                    .content(content)
                    .timestamp(sysdate)
                    .build();
    }

    static Stream<TokenValidationResultDTO> unusableTokenAnswers() {
        return Stream.of(tokenResult(FAILURE_RESULT, null), tokenResult(FAILURE_RESULT, ERROR_CODE),
                         tokenResult(SUCCESS_RESULT, ERROR_CODE), null);
    }

    @Test
    void shouldAcceptThePurchaseTokenWhenCoreConfirmsIt() {
        when(coreApiClient.validateToken(USER_ID, VALID_TOKEN)).thenReturn(tokenResult(SUCCESS_RESULT, null));

        commonService.validatePurchaseToken(USER_ID, VALID_TOKEN);

        verifyNoInteractions(journalService);
    }

    @ParameterizedTest
    @ValueSource(ints = {10050, 10051})
    void shouldRejectThePurchaseTokenWithTheCoreCode(int code) {
        when(coreApiClient.validateToken(USER_ID, INVALID_TOKEN)).thenReturn(tokenResult(FAILURE_RESULT, code));

        InvalidUserException exception = assertThrows(InvalidUserException.class,
                                                      () -> commonService.validatePurchaseToken(USER_ID, INVALID_TOKEN));

        assertEquals(code, exception.getError().errorCode);
        verify(journalService).save(any(Journal.class));
    }

    @ParameterizedTest
    @MethodSource("unusableTokenAnswers")
    void shouldReportCoreUnavailableForAnyOtherTokenAnswer(TokenValidationResultDTO answer) {
        when(coreApiClient.validateToken(USER_ID, INVALID_TOKEN)).thenReturn(answer);

        assertThrows(CoreUnavailableException.class, () -> commonService.validatePurchaseToken(USER_ID, INVALID_TOKEN));
        verifyNoInteractions(journalService);
    }

    @Test
    void shouldReportCoreUnavailableWhenTheTokenCheckFails() {
        when(coreApiClient.validateToken(USER_ID, VALID_TOKEN)).thenThrow(new ResourceAccessException("connect timed out"));

        assertThrows(CoreUnavailableException.class, () -> commonService.validatePurchaseToken(USER_ID, VALID_TOKEN));
    }

    private static TokenValidationResultDTO tokenResult(String result, Integer errorCode) {
        TokenValidationResultDTO dto = new TokenValidationResultDTO();
        dto.setResult(result);
        dto.setErrorCode(errorCode);
        return dto;
    }
}
