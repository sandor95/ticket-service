package hu.otp.ticket.service.core.api.payment;

import static hu.otp.ticket.service.Const.X_USER_TOKEN;
import static hu.otp.ticket.service.core.api.CoreApiApplication.APP_NAME;
import static org.apache.commons.lang3.StringUtils.isBlank;

import hu.otp.ticket.service.UserTokenHeader;
import hu.otp.ticket.service.core.api.exception.TokenError;
import hu.otp.ticket.service.core.api.exception.TokenException;
import hu.otp.ticket.service.core.api.model.Payment;
import hu.otp.ticket.service.core.api.payment.exception.PaymentError;
import hu.otp.ticket.service.core.api.payment.exception.PaymentException;
import hu.otp.ticket.service.core.api.payment.exception.PaymentStatusConflictException;
import hu.otp.ticket.service.core.api.payment.model.PaymentRequestDTO;
import hu.otp.ticket.service.core.api.payment.model.PaymentResponseDTO;
import hu.otp.ticket.service.core.api.payment.model.PaymentStatusDTO;
import hu.otp.ticket.service.core.api.tokenvalidation.validator.UserTokenValidator;
import hu.otp.ticket.service.journal.JournalService;
import hu.otp.ticket.service.journal.model.Journal;
import hu.otp.ticket.service.journal.model.JournalType;
import hu.otp.ticket.service.util.MoneyRules;
import hu.otp.ticket.service.util.Util;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
public class PaymentController {

    private final UserTokenValidator tokenFormalValidator;

    private final PaymentConverter paymentConverter;

    private final PaymentService paymentService;

    private final PaymentStatusService paymentStatusService;

    private final JournalService journalService;

    @Autowired
    public PaymentController(@Qualifier("tokenValidator") UserTokenValidator tokenValidator,
                             PaymentConverter paymentConverter, PaymentService paymentService,
                             PaymentStatusService paymentStatusService, JournalService journalService) {
        this.tokenFormalValidator = tokenValidator;
        this.paymentConverter = paymentConverter;
        this.paymentService = paymentService;
        this.paymentStatusService = paymentStatusService;
        this.journalService = journalService;
    }

    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Successful payment", useReturnTypeSchema = true),
        @ApiResponse(responseCode = "400", description = "Invalid parameters or payment failed, details in response body",
                content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE)),
        @ApiResponse(responseCode = "401", description = "User token is missing, expired or invalid",
                content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE)),
        @ApiResponse(responseCode = "409", description = "The transaction was voided (10107) or refunded (10108), is in "
                + "progress (10109), or another payment of the card is in progress (10110)",
                content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE)),
        @ApiResponse(responseCode = "500", description = "Technical error occurred, details in response body",
                content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE))
    })
    @Operation(operationId = "pay", description = "Creates a seat reservation and fully handles payment transaction",
                parameters = {@Parameter(name = X_USER_TOKEN, in = ParameterIn.HEADER, description = "User token",
                            content = @Content(schema = @Schema(implementation = String.class)))}
    )
    @PostMapping("/pay")
    public PaymentResponseDTO pay(HttpServletRequest request,
                                  @RequestBody PaymentRequestDTO requestDTO) throws PaymentException, TokenException {
        log.info("Payment request received with ID: {}", requestDTO.paymentTransactionId());
        validateParameters(requestDTO);
        String token = UserTokenHeader.read(request).tokenOr(() -> new TokenException(TokenError.EXPIRED_OR_INVALID));
        tokenFormalValidator.validate(requestDTO.userId(), token, null);
        Payment approvedPayment = paymentService.pay(requestDTO);
        log.info("Successful payment: {}", approvedPayment.getPaymentTransactionId());
        PaymentResponseDTO responseDTO = paymentConverter.convertToDTO(approvedPayment);
        saveJournal(responseDTO);
        return responseDTO;
    }

    @ApiResponse(responseCode = "200", description = "Status of the payment transaction", useReturnTypeSchema = true)
    @Operation(operationId = "getPaymentStatus", description = "Returns the status of a payment transaction: PAID, "
            + "REJECTED, VOIDED, REFUNDED, IN_PROGRESS or NOT_FOUND")
    @GetMapping("/pay/{transactionId}")
    public PaymentStatusDTO getPaymentStatus(@PathVariable String transactionId) {
        return paymentStatusService.getStatus(transactionId);
    }

    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "The transaction is voided or was rejected",
                useReturnTypeSchema = true),
        @ApiResponse(responseCode = "409", description = "The transaction is paid, refunded or in progress",
                content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                        schema = @Schema(implementation = PaymentStatusDTO.class)))
    })
    @Operation(operationId = "voidPayment", description = "Makes sure that a payment transaction never debits")
    @PostMapping("/pay/{transactionId}/void")
    public PaymentStatusDTO voidPayment(@PathVariable String transactionId) throws PaymentStatusConflictException {
        log.info("Void request received for payment: {}", transactionId);
        return paymentStatusService.voidPayment(transactionId);
    }

    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "The payment is refunded", useReturnTypeSchema = true),
        @ApiResponse(responseCode = "409", description = "The transaction is not paid",
                content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                        schema = @Schema(implementation = PaymentStatusDTO.class)))
    })
    @Operation(operationId = "refundPayment", description = "Credits a paid transaction back to its card")
    @PostMapping("/pay/{transactionId}/refund")
    public PaymentStatusDTO refundPayment(@PathVariable String transactionId) throws PaymentStatusConflictException {
        log.info("Refund request received for payment: {}", transactionId);
        return paymentStatusService.refund(transactionId);
    }

    private void validateParameters(PaymentRequestDTO requestDTO) throws PaymentException {
        if (hasInvalidParameter(requestDTO)) {
            throw new PaymentException(PaymentError.INVALID_PARAMETERS, requestDTO.paymentTransactionId());
        }
    }

    private boolean hasInvalidParameter(PaymentRequestDTO requestDTO) {
        return requestDTO.userId() == null
               || isBlank(requestDTO.cardId())
               || !MoneyRules.isValidAmount(requestDTO.amount(), requestDTO.currency())
               || requestDTO.currency() == null
               || isBlank(requestDTO.paymentTransactionId());
    }

    private void saveJournal(PaymentResponseDTO paymentResponseDTO) {
        Journal journal = Journal.builder()
                                .application(APP_NAME)
                                .type(JournalType.PAYMENT)
                                .timestamp(Util.sysdate())
                                .content(createJournalContent(paymentResponseDTO))
                                .build();
        journalService.save(journal);
    }

    private String createJournalContent(PaymentResponseDTO response) {
        return "Successful payment transaction!\n".concat("Response: ").concat(response.toString());
    }
}