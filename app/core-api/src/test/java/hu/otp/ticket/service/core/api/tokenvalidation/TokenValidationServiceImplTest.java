package hu.otp.ticket.service.core.api.tokenvalidation;

import static hu.otp.ticket.service.core.api.tokenvalidation.model.ValidationResult.FAILURE;
import static hu.otp.ticket.service.core.api.tokenvalidation.model.ValidationResult.SUCCESS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import hu.otp.ticket.service.core.api.exception.TokenError;
import hu.otp.ticket.service.core.api.exception.TokenException;
import hu.otp.ticket.service.core.api.tokenvalidation.model.TokenValidationResultDTO;
import hu.otp.ticket.service.core.api.tokenvalidation.validator.UserTokenValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

@ExtendWith(MockitoExtension.class)
class TokenValidationServiceImplTest {

    @Mock
    UserTokenValidator tokenValidator;

    @InjectMocks
    TokenValidationServiceImpl validationService;

    @Test
    void shouldReturnSuccessfulResultWhenTokenIsValid() throws TokenException {
        // given
        String token = "some-token";
        Long userId = 123L;
        TokenValidationResultDTO expectedResult = TokenValidationResultDTO.builder().result(SUCCESS).build();
        doNothing().when(tokenValidator).validate(eq(userId), eq(token), any());

        // when
        TokenValidationResultDTO actualResult = validationService.validate(userId, token);

        // then
        assertEquals(expectedResult, actualResult);
    }

    @Test
    void shouldReturnFailureResultWhenTokenIsInvalid() throws TokenException {
        // given
        String token = "some-token";
        Long userId = 123L;
        TokenValidationResultDTO expectedResult = TokenValidationResultDTO.builder().result(FAILURE).errorCode(10051).build();
        doThrow(new TokenException(TokenError.EXPIRED_OR_INVALID)).when(tokenValidator).validate(eq(userId), eq(token), any());

        // when
        TokenValidationResultDTO actualResult = validationService.validate(userId, token);

        // then
        assertEquals(expectedResult, actualResult);
    }

    @Test
    void shouldLogOnlyUserIdWhenTokenIsValidated() throws TokenException {
        // given
        String token = "secret-token-value";
        Logger logger = (Logger) LoggerFactory.getLogger(TokenValidationServiceImpl.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        doThrow(new TokenException(TokenError.EXPIRED_OR_INVALID)).when(tokenValidator).validate(eq(123L), eq(token), any());

        // when
        validationService.validate(123L, token);
        logger.detachAppender(appender);

        // then
        assertTrue(appender.list.stream().anyMatch(event -> event.getFormattedMessage().contains("123")));
        assertTrue(appender.list.stream().noneMatch(event -> event.getFormattedMessage().contains(token)));
    }
}
