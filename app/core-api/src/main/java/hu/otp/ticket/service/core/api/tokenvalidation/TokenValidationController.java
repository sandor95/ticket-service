package hu.otp.ticket.service.core.api.tokenvalidation;

import static hu.otp.ticket.service.Const.X_USER_TOKEN;
import static hu.otp.ticket.service.core.api.CoreApiApplication.APP_NAME;

import hu.otp.ticket.service.UserTokenHeader;
import hu.otp.ticket.service.core.api.exception.TokenError;
import hu.otp.ticket.service.core.api.tokenvalidation.model.TokenValidationResultDTO;
import hu.otp.ticket.service.core.api.tokenvalidation.model.ValidationResult;
import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalType;
import hu.otp.ticket.service.util.Util;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RequiredArgsConstructor
@RestController
@RequestMapping("/token")
public class TokenValidationController {

    private final TokenValidationServiceImpl validationService;

    private final JournalService journalService;

    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "The given token is valid", useReturnTypeSchema = true)
    })
    @Operation(operationId = "validate",
            description = "Validates the token given in header",
            parameters = {@Parameter(name = X_USER_TOKEN, in = ParameterIn.HEADER, description = "User token",
                        content = @Content(schema = @Schema(implementation = String.class))),
                          @Parameter(name = "userId", in = ParameterIn.PATH, description = "User id")}
    )
    @PostMapping("/validate/{userId}")
    public TokenValidationResultDTO validate(HttpServletRequest request,
                                             @PathVariable Long userId) {
        UserTokenHeader header = UserTokenHeader.read(request);
        TokenValidationResultDTO validationResultDTO = header.isDuplicate() ? invalidTokenResult()
                                                                            : validationService.validate(userId, header.token());
        saveJournal(userId, validationResultDTO);
        return validationResultDTO;
    }

    private void saveJournal(Long userId, TokenValidationResultDTO validationResultDTO) {
        Journal journal = Journal.builder()
                                .user(userId.toString())
                                .application(APP_NAME)
                                .type(JournalType.TOKEN_VALIDATION)
                                .timestamp(Util.sysdate())
                                .content(createJournalContent(userId, validationResultDTO))
                                .build();
        journalService.save(journal);
    }

    private String createJournalContent(Long userId, TokenValidationResultDTO validationResultDTO) {
        return "Token validation requested for user: [" + userId + "]\n"
                + "Result: " + validationResultDTO;
    }

    private static TokenValidationResultDTO invalidTokenResult() {
        return TokenValidationResultDTO.builder()
                                       .result(ValidationResult.FAILURE)
                                       .errorCode(TokenError.EXPIRED_OR_INVALID.errorCode)
                                       .build();
    }
}
