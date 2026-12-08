package hu.otp.ticket.service.main.api.controller;

import static hu.otp.ticket.service.Const.*;

import hu.otp.ticket.service.UserTokenHeader;
import hu.otp.ticket.service.main.api.common.TokenValidationService;
import hu.otp.ticket.service.main.api.exception.TokenValidationException;
import hu.otp.ticket.service.ticket.api.client.model.ReservationResponseDTO;
import hu.otp.ticket.service.ticketapi.client.TicketApiClient;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;


@Slf4j
@RequiredArgsConstructor
@RestController
public class ReservationController {

    private static final int OUTCOME_PENDING = 20999;

    private final TokenValidationService tokenValidationService;

    private final TicketApiClient ticketApiClient;

    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Seat reservation was successful", useReturnTypeSchema = true),
        @ApiResponse(responseCode = "202", description = "Outcome pending, error code 20999; repeat the request to learn it",
                     useReturnTypeSchema = true)
    })
    @Operation(operationId = "reserveSeat",
            description = "Reserve a seat for an event",
            parameters = {@Parameter(name = X_USER_TOKEN, in = ParameterIn.HEADER, description = "User token",
                                content = @Content(schema = @Schema(implementation = String.class))),
                          @Parameter(name = EVENT_ID_PARAM, in = ParameterIn.QUERY, description = "Event ID",
                                content = @Content(schema = @Schema(implementation = Long.class))),
                          @Parameter(name = SEAT_CODE_PARAM, in = ParameterIn.QUERY, description = "Seat code at the event",
                                content = @Content(schema = @Schema(implementation = String.class))),
                          @Parameter(name = USER_ID_PARAM, in = ParameterIn.QUERY, description = "Logged user ID",
                                content = @Content(schema = @Schema(implementation = Long.class))),
                          @Parameter(name = CARD_ID_PARAM, in = ParameterIn.QUERY, description = "Seat code for the event",
                                content = @Content(schema = @Schema(implementation = String.class)))}
    )
    @PostMapping("/reservation")
    public ResponseEntity<ReservationResponseDTO> reserve(HttpServletRequest request,
                                          @RequestParam(EVENT_ID_PARAM) Long eventId,
                                          @RequestParam(SEAT_CODE_PARAM) String seatCode,
                                          @RequestParam(USER_ID_PARAM) Long userId,
                                          @RequestParam(CARD_ID_PARAM) String cardId) throws TokenValidationException {
        String token = UserTokenHeader.read(request).tokenOr(TokenValidationException::invalidToken);
        tokenValidationService.validateToken(userId, token);
        try {
            ResponseEntity<ReservationResponseDTO> answer = ticketApiClient.reserveSeat(eventId, seatCode, userId, cardId,
                                                                                        token);
            return ResponseEntity.status(answer.getStatusCode()).body(answer.getBody());
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().is5xxServerError() && !TicketApiAnswer.hasErrorCode(ex.getResponseBodyAsString())) {
                return noAnswer(ex);
            }
            throw ex;
        } catch (RestClientException ex) {
            return noAnswer(ex);
        }
    }

    // NOTE: main-api cannot tell whether ticket-api started the purchase, so no answer means pending (plan section 3.5)
    private static ResponseEntity<ReservationResponseDTO> noAnswer(RestClientException exception) {
        log.warn("No answer from ticket-api: the outcome is pending", exception);
        ReservationResponseDTO pending = new ReservationResponseDTO().success(false).errorCode(OUTCOME_PENDING);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(pending);
    }
}