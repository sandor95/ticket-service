package hu.otp.partner.hold;

import hu.otp.partner.exception.PartnerErrorDTO;
import hu.otp.partner.hold.model.CancelRequestDTO;
import hu.otp.partner.hold.model.TicketRequest;
import hu.otp.partner.hold.model.TicketStatusDTO;
import hu.otp.partner.reservation.ReservationValidator;
import hu.otp.partner.reservation.exception.ReservationException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RequiredArgsConstructor
@RestController
public class SeatHoldController {

    static final String CALLER_HEADER = "x-api-name";

    static final String TRANSACTION_HEADER = "x-transaction-id";

    static final int MAX_TRANSACTION_ID_LENGTH = 64;

    static final int MAX_REASON_LENGTH = 255;

    private final ReservationValidator validator;

    private final SeatHoldService seatHoldService;

    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Seat held by this transaction, or already sold to it",
                useReturnTypeSchema = true),
        @ApiResponse(responseCode = "400", description = "Missing or invalid transaction id"),
        @ApiResponse(responseCode = "422", description = "Hold rejected, details in response body",
                content = @Content(schema = @Schema(implementation = PartnerErrorDTO.class)))
    })
    @Operation(operationId = "hold", description = "Hold a seat for the caller's transaction until the hold expires.")
    @PostMapping("/hold/event/{eventId}/seat/{seatCode}")
    public TicketStatusDTO hold(@PathVariable String eventId, @PathVariable String seatCode,
                                @RequestHeader(CALLER_HEADER) String caller,
                                @RequestHeader(TRANSACTION_HEADER) String transactionId) throws ReservationException {
        return seatHoldService.hold(request(eventId, seatCode, caller, transactionId));
    }

    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Seat sold to this transaction", useReturnTypeSchema = true),
        @ApiResponse(responseCode = "400", description = "Missing or invalid transaction id"),
        @ApiResponse(responseCode = "422", description = "Confirm rejected, details in response body",
                content = @Content(schema = @Schema(implementation = PartnerErrorDTO.class)))
    })
    @Operation(operationId = "confirm", description = "Sell the seat held by the caller's transaction, or a free seat.")
    @PostMapping("/confirm/event/{eventId}/seat/{seatCode}")
    public TicketStatusDTO confirm(@PathVariable String eventId, @PathVariable String seatCode,
                                   @RequestHeader(CALLER_HEADER) String caller,
                                   @RequestHeader(TRANSACTION_HEADER) String transactionId) throws ReservationException {
        return seatHoldService.confirm(request(eventId, seatCode, caller, transactionId));
    }

    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Hold released, or nothing to cancel", useReturnTypeSchema = true),
        @ApiResponse(responseCode = "400", description = "Missing or invalid transaction id or reason"),
        @ApiResponse(responseCode = "409", description = "The seat is sold to this transaction",
                content = @Content(schema = @Schema(implementation = PartnerErrorDTO.class)))
    })
    @Operation(operationId = "cancel", description = "Release the seat held by the caller's transaction.")
    @PostMapping("/cancel/event/{eventId}/seat/{seatCode}")
    public TicketStatusDTO cancel(@PathVariable String eventId, @PathVariable String seatCode,
                                  @RequestHeader(CALLER_HEADER) String caller,
                                  @RequestHeader(TRANSACTION_HEADER) String transactionId,
                                  @RequestBody CancelRequestDTO body) throws ReservationException {
        String reason = body.reason();
        if (reason == null || reason.isBlank() || reason.length() > MAX_REASON_LENGTH) {
            throw new InvalidSeatRequestException("reason must have 1 to 255 characters");
        }
        return seatHoldService.cancel(request(eventId, seatCode, caller, transactionId), reason);
    }

    private TicketRequest request(String eventId, String seatCode, String caller, String transactionId)
            throws ReservationException {
        if (transactionId.isBlank() || transactionId.length() > MAX_TRANSACTION_ID_LENGTH) {
            throw new InvalidSeatRequestException("x-transaction-id must have 1 to 64 characters");
        }
        validator.validateRequestParameters(eventId, seatCode);
        return new TicketRequest(Long.parseLong(eventId), seatCode.toUpperCase(), caller, transactionId);
    }
}
