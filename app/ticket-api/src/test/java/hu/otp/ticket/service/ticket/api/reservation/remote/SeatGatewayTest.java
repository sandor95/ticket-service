package hu.otp.ticket.service.ticket.api.reservation.remote;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import java.time.Instant;

import hu.otp.ticket.service.partner.client.PartnerClient;
import hu.otp.ticket.service.partner.client.model.TicketStatusDTO;
import hu.otp.ticket.service.partner.client.model.TicketStatusDTO.StatusEnum;
import hu.otp.ticket.service.ticket.api.model.Reservation;
import hu.otp.ticket.service.ticket.api.reservation.model.RemoteOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SeatGatewayTest {

    private static final String TX = "tx-1";

    private static final String WHY = "payment rejected 10101";

    private static final Instant EXPIRES_AT = Instant.parse("2026-12-03T12:30:00Z");

    @Mock
    private PartnerClient partnerClient;

    @InjectMocks
    private SeatGateway seatGateway;

    private final Reservation reservation = Reservation.builder().transactionId(TX).eventId(7L).seatCode("S1").build();

    @Test
    void shouldReturnTheHoldExpiry() {
        when(partnerClient.holdSeat("7", "S1", TX)).thenReturn(answer(StatusEnum.HELD, EXPIRES_AT.toEpochMilli(), null));

        assertEquals(RemoteOutcome.success(EXPIRES_AT), seatGateway.hold(reservation));
    }

    @Test
    void shouldTreatHoldAnswerWithoutExpiryAsUnknown() {
        when(partnerClient.holdSeat("7", "S1", TX)).thenReturn(answer(StatusEnum.HELD, null, null));

        assertEquals(RemoteOutcome.unknown(), seatGateway.hold(reservation));
    }

    @Test
    void shouldTreatSoldAnswerToHoldAsUnknown() {
        when(partnerClient.holdSeat("7", "S1", TX)).thenReturn(answer(StatusEnum.SOLD, EXPIRES_AT.toEpochMilli(), 5L));

        assertEquals(RemoteOutcome.unknown(), seatGateway.hold(reservation));
    }

    @Test
    void shouldTreatEmptyHoldAnswerAsUnknown() {
        when(partnerClient.holdSeat("7", "S1", TX)).thenReturn(null);

        assertEquals(RemoteOutcome.unknown(), seatGateway.hold(reservation));
    }

    @ParameterizedTest
    @ValueSource(ints = {90001, 90002, 90010, 90090})
    void shouldRejectHoldWithThePartnerCode(int code) {
        when(partnerClient.holdSeat("7", "S1", TX)).thenThrow(RemoteErrors.error(422, code));

        assertEquals(RemoteOutcome.rejected(code), seatGateway.hold(reservation));
    }

    @Test
    void shouldTreatHoldErrorWithOtherCodeAsUnknown() {
        when(partnerClient.holdSeat("7", "S1", TX)).thenThrow(RemoteErrors.error(422, 90011));

        assertEquals(RemoteOutcome.unknown(), seatGateway.hold(reservation));
    }

    @Test
    void shouldReturnThePartnerReservationIdOfTheSale() {
        when(partnerClient.confirmSeat("7", "S1", TX)).thenReturn(answer(StatusEnum.SOLD, null, 123L));

        assertEquals(RemoteOutcome.success(123L), seatGateway.confirm(reservation));
    }

    @Test
    void shouldTreatSaleWithoutReservationIdAsUnknown() {
        when(partnerClient.confirmSeat("7", "S1", TX)).thenReturn(answer(StatusEnum.SOLD, null, null));

        assertEquals(RemoteOutcome.unknown(), seatGateway.confirm(reservation));
    }

    @Test
    void shouldTreatNotSoldConfirmAnswerAsUnknown() {
        when(partnerClient.confirmSeat("7", "S1", TX)).thenReturn(answer(StatusEnum.HELD, null, 123L));

        assertEquals(RemoteOutcome.unknown(), seatGateway.confirm(reservation));
    }

    @Test
    void shouldTreatEmptyConfirmAnswerAsUnknown() {
        when(partnerClient.confirmSeat("7", "S1", TX)).thenReturn(null);

        assertEquals(RemoteOutcome.unknown(), seatGateway.confirm(reservation));
    }

    @ParameterizedTest
    @ValueSource(ints = {90010, 90090})
    void shouldRejectConfirmWithThePartnerCode(int code) {
        when(partnerClient.confirmSeat("7", "S1", TX)).thenThrow(RemoteErrors.error(422, code));

        assertEquals(RemoteOutcome.rejected(code), seatGateway.confirm(reservation));
    }

    @Test
    void shouldTreatConfirmOfUnknownSeatAsUnknown() {
        when(partnerClient.confirmSeat("7", "S1", TX)).thenThrow(RemoteErrors.error(422, 90002));

        assertEquals(RemoteOutcome.unknown(), seatGateway.confirm(reservation));
    }

    @Test
    void shouldReturnTheReleasedSeatStatus() {
        when(partnerClient.cancelSeat("7", "S1", TX, WHY)).thenReturn(answer(StatusEnum.FREE, null, null));

        assertEquals(RemoteOutcome.success(StatusEnum.FREE), seatGateway.cancel(reservation, WHY));
    }

    @Test
    void shouldReturnThatThereWasNothingToCancel() {
        when(partnerClient.cancelSeat("7", "S1", TX, WHY)).thenReturn(answer(StatusEnum.NOTHING_TO_CANCEL, null, null));

        assertEquals(RemoteOutcome.success(StatusEnum.NOTHING_TO_CANCEL), seatGateway.cancel(reservation, WHY));
    }

    @Test
    void shouldTreatOtherCancelAnswerAsUnknown() {
        when(partnerClient.cancelSeat("7", "S1", TX, WHY)).thenReturn(answer(StatusEnum.HELD, null, null));

        assertEquals(RemoteOutcome.unknown(), seatGateway.cancel(reservation, WHY));
    }

    @Test
    void shouldTreatEmptyCancelAnswerAsUnknown() {
        when(partnerClient.cancelSeat("7", "S1", TX, WHY)).thenReturn(null);

        assertEquals(RemoteOutcome.unknown(), seatGateway.cancel(reservation, WHY));
    }

    @Test
    void shouldRejectCancelOfSoldSeat() {
        when(partnerClient.cancelSeat("7", "S1", TX, WHY)).thenThrow(RemoteErrors.error(409, 90011));

        assertEquals(RemoteOutcome.rejected(90011), seatGateway.cancel(reservation, WHY));
    }

    private static TicketStatusDTO answer(StatusEnum status, Long holdExpiresAt, Long reservationId) {
        TicketStatusDTO answer = new TicketStatusDTO();
        answer.setStatus(status);
        answer.setHoldExpiresAt(holdExpiresAt);
        answer.setReservationId(reservationId);
        return answer;
    }
}
