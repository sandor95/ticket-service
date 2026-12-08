package hu.otp.ticket.service.ticket.api.common;

import static hu.otp.ticket.service.ticket.api.TicketApiApplication.APP_NAME;

import java.util.Set;

import hu.otp.ticket.service.core.api.client.model.TokenValidationResultDTO;
import hu.otp.ticket.service.coreapi.client.CoreApiClient;
import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalType;
import hu.otp.ticket.service.ticket.api.exception.CoreUnavailableException;
import hu.otp.ticket.service.ticket.api.exception.InvalidUserException;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError;
import hu.otp.ticket.service.util.Util;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

@Slf4j
@RequiredArgsConstructor
@Service
public class CommonServiceImpl implements CommonService {

    private static final String TOKEN_VALID_RESULT = "SUCCESS";

    private static final String TOKEN_INVALID_RESULT = "FAILURE";

    private static final Set<Integer> TOKEN_ERROR_CODES = Set.of(10050, 10051);

    private final CoreApiClient coreApiClient;

    private final JournalService journalService;

    @Override
    public void validateToken(Long userId, String token) {
        log.debug("User token validation...");
        TokenValidationResultDTO validationResultDTO = coreApiClient.validateToken(userId, token);
        if (isValidationFailed(validationResultDTO)) {
            saveJournal(userId, validationResultDTO);
            log.warn("Token validation failed! Result: {}", validationResultDTO);
            throw new InvalidUserException(ReservationError.getTokenError(validationResultDTO.getErrorCode()));
        }
        log.debug("User token validation was successful");
    }

    // NOTE: plan section 4 step 1: only a FAILURE with 10050 or 10051 is a 401; core-api unreachable or any other
    // answer is 503 20999, because nothing is stored yet
    @Override
    public void validatePurchaseToken(Long userId, String token) {
        TokenValidationResultDTO result;
        try {
            result = coreApiClient.validateToken(userId, token);
        } catch (RestClientException ex) {
            log.warn("Token check of user {} failed", userId, ex);
            throw new CoreUnavailableException();
        }
        if (isRejectedToken(result)) {
            saveJournal(userId, result);
            throw new InvalidUserException(ReservationError.getTokenError(result.getErrorCode()));
        }
        if (result == null || isValidationFailed(result)) {
            log.warn("Token check of user {} answered {}", userId, result);
            throw new CoreUnavailableException();
        }
    }

    // NOTE: ADR-0013 (D23R-4): a repeated token header is rejected without asking core-api; the journal entry is the
    // one of an invalid token, with the answer core-api gives for it
    @Override
    public void rejectRepeatedToken(Long userId) {
        TokenValidationResultDTO invalidAnswer = new TokenValidationResultDTO();
        invalidAnswer.setResult(TOKEN_INVALID_RESULT);
        invalidAnswer.setErrorCode(ReservationError.TOKEN_INVALID.errorCode);
        saveJournal(userId, invalidAnswer);
        throw new InvalidUserException(ReservationError.TOKEN_INVALID);
    }

    private static boolean isRejectedToken(TokenValidationResultDTO result) {
        return result != null && !TOKEN_VALID_RESULT.equalsIgnoreCase(result.getResult())
               && result.getErrorCode() != null && TOKEN_ERROR_CODES.contains(result.getErrorCode());
    }

    private void saveJournal(Long userId, TokenValidationResultDTO validationResultDTO) {
        String contentSkeleton = "Token validation failed! User id: [%s]\nResult:\n%s";
        Journal journal = Journal.builder()
                                .application(APP_NAME)
                                .user(String.valueOf(userId))
                                .type(JournalType.TOKEN_VALIDATION)
                                .content(String.format(contentSkeleton, userId, validationResultDTO))
                                .timestamp(Util.sysdate())
                                .build();
        journalService.save(journal);
    }

    private boolean isValidationFailed(TokenValidationResultDTO validationResultDTO) {
        return !(TOKEN_VALID_RESULT.equalsIgnoreCase(validationResultDTO.getResult()))
                || validationResultDTO.getErrorCode() != null;
    }
}