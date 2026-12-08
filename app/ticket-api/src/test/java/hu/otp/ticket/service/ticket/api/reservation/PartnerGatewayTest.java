package hu.otp.ticket.service.ticket.api.reservation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;

import hu.otp.ticket.service.partner.client.PartnerClient;
import hu.otp.ticket.service.ticket.api.common.PartnerErrorMapper;
import hu.otp.ticket.service.ticket.api.exception.PartnerRejectedException;
import hu.otp.ticket.service.ticket.api.partnerquery.EventConverter;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

// NOTE: T-17: every pre-check partner answer that is not a definite rejection is "partner not available"
@ExtendWith(MockitoExtension.class)
class PartnerGatewayTest {

    private static final long EVENT_ID = 1L;

    @Mock
    private PartnerClient partnerClient;

    @Mock
    private EventConverter eventConverter;

    @Spy
    private PartnerErrorMapper partnerErrorMapper = new PartnerErrorMapper();

    @InjectMocks
    private PartnerGateway partnerGateway;

    @Test
    void shouldAnswerPartnerNotAvailableWhenTheEventListIsUnreadable() {
        // given
        when(partnerClient.getEvents()).thenThrow(new RestClientException("Error while extracting response"));

        // when, then
        assertNotAvailable(() -> partnerGateway.getAllEvents());
    }

    @Test
    void shouldAnswerPartnerNotAvailableWhenTheEventDetailsAreUnreadable() {
        // given
        when(partnerClient.getEvent(EVENT_ID)).thenThrow(new RestClientException("Error while extracting response"));

        // when, then
        assertNotAvailable(() -> partnerGateway.getEvent(EVENT_ID));
    }

    @ParameterizedTest
    @CsvSource({"400,'{\"errorCode\":12345}'", "400,'not json'", "404,''"})
    void shouldAnswerPartnerNotAvailableWhenClientErrorHasNoKnownCode(int status, String body) {
        // given
        when(partnerClient.getEvent(EVENT_ID)).thenThrow(partnerError(status, body));

        // when, then
        assertNotAvailable(() -> partnerGateway.getEvent(EVENT_ID));
    }

    @Test
    void shouldKeepTheDefiniteRejectionOfThePartner() {
        // given
        when(partnerClient.getEvent(EVENT_ID)).thenThrow(partnerError(404, "{\"success\":false,\"errorCode\":90001}"));

        // when
        PartnerRejectedException rejected = assertThrows(PartnerRejectedException.class,
                                                         () -> partnerGateway.getEvent(EVENT_ID));

        // then
        assertEquals(ReservationError.EVENT_NOT_EXISTS, rejected.getError());
    }

    private static void assertNotAvailable(Runnable call) {
        PartnerRejectedException rejected = assertThrows(PartnerRejectedException.class, call::run);
        assertEquals(ReservationError.PARTNER_NOT_AVAILABLE, rejected.getError());
    }

    private static HttpClientErrorException partnerError(int status, String body) {
        return HttpClientErrorException.create(HttpStatus.valueOf(status), "error", new HttpHeaders(),
                                               body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }
}
