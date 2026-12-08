package hu.otp.ticket.service.core.api.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;

import hu.otp.ticket.service.core.api.tokenvalidation.TokenValidationController;
import hu.otp.ticket.service.core.api.tokenvalidation.TokenValidationServiceImpl;
import hu.otp.ticket.service.core.api.tokenvalidation.model.TokenValidationResultDTO;
import hu.otp.ticket.service.core.api.tokenvalidation.model.ValidationResult;
import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = TokenValidationController.class)
class TokenValidationContractTest {

    private static final String VALIDATE_PATH = "/token/validate/{userId}";

    private static final String USER_TOKEN_HEADER = "x-user-token";

    private static final Long USER_ID = 1000L;

    private static final String USER_TOKEN =
            "dGVzenQuYWxhZGFyQG90cG1vYmlsLmNvbSYxMDAwJkY2N0My"
            + "QkNCRkNGQTMwRkNDQjM2RjcyRENBMjJBODE3";

    private static final Integer EXPIRED_OR_INVALID_CODE = 10051;

    private static final Integer TOKEN_MISSING_CODE = 10050;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TokenValidationServiceImpl validationService;

    @MockitoBean
    private JournalService journalService;

    @Test
    void shouldReturnSuccessWhenTokenIsValid() throws Exception {
        TokenValidationResultDTO validResult = TokenValidationResultDTO.builder().result(ValidationResult.SUCCESS).build();
        when(validationService.validate(USER_ID, USER_TOKEN)).thenReturn(validResult);
        String expectedBody = ContractJson.read("token-valid.json");

        MockHttpServletResponse response = mockMvc.perform(post(VALIDATE_PATH, USER_ID).header(USER_TOKEN_HEADER, USER_TOKEN))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(validationService).validate(USER_ID, USER_TOKEN);
        verify(journalService).save(any(Journal.class));
    }

    @Test
    void shouldReturnFailureWithErrorCodeWhenTokenIsInvalid() throws Exception {
        TokenValidationResultDTO invalidResult = TokenValidationResultDTO.builder()
                                                                         .result(ValidationResult.FAILURE)
                                                                         .errorCode(EXPIRED_OR_INVALID_CODE)
                                                                         .build();
        when(validationService.validate(USER_ID, USER_TOKEN)).thenReturn(invalidResult);
        String expectedBody = ContractJson.read("token-invalid.json");

        MockHttpServletResponse response = mockMvc.perform(post(VALIDATE_PATH, USER_ID).header(USER_TOKEN_HEADER, USER_TOKEN))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(expectedBody, response.getContentAsString(StandardCharsets.UTF_8));
        verify(validationService).validate(USER_ID, USER_TOKEN);
        verify(journalService).save(any(Journal.class));
    }

    @Test
    void shouldJournalOnlyUserIdWhenTokenIsValidated() throws Exception {
        TokenValidationResultDTO validResult = TokenValidationResultDTO.builder().result(ValidationResult.SUCCESS).build();
        when(validationService.validate(USER_ID, USER_TOKEN)).thenReturn(validResult);
        ArgumentCaptor<Journal> journal = ArgumentCaptor.forClass(Journal.class);

        mockMvc.perform(post(VALIDATE_PATH, USER_ID).header(USER_TOKEN_HEADER, USER_TOKEN));

        verify(journalService).save(journal.capture());
        assertEquals(USER_ID.toString(), journal.getValue().getUser());
        assertFalse(journal.getValue().getContent().contains(USER_TOKEN));
        assertTrue(journal.getValue().getContent().contains(USER_ID.toString()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"X-User-Token", "X-USER-TOKEN"})
    void shouldTreatNonLowerCaseTokenHeaderAsMissing(String tokenHeader) throws Exception {
        TokenValidationResultDTO missingResult = TokenValidationResultDTO.builder()
                                                                         .result(ValidationResult.FAILURE)
                                                                         .errorCode(TOKEN_MISSING_CODE)
                                                                         .build();
        when(validationService.validate(USER_ID, null)).thenReturn(missingResult);

        MockHttpServletResponse response = mockMvc.perform(post(VALIDATE_PATH, USER_ID).header(tokenHeader, USER_TOKEN))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches("{\"result\":\"FAILURE\",\"errorCode\":10050}",
                                   response.getContentAsString(StandardCharsets.UTF_8));
        verify(validationService).validate(USER_ID, null);
    }

    @ParameterizedTest
    @ValueSource(strings = {"x-user-token", "X-User-Token"})
    void shouldRejectRepeatedTokenHeaderAsInvalid(String secondHeader) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(post(VALIDATE_PATH, USER_ID).header(USER_TOKEN_HEADER, USER_TOKEN)
                                                                                      .header(secondHeader, USER_TOKEN))
                                                  .andReturn().getResponse();

        assertEquals(HttpStatus.OK.value(), response.getStatus());
        ContractJson.assertMatches(ContractJson.read("token-invalid.json"), response.getContentAsString(StandardCharsets.UTF_8));
        verifyNoInteractions(validationService);
        verify(journalService).save(any(Journal.class));
    }
}
