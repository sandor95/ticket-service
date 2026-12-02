package hu.otp.ticket.service.ticket.api.partnerquery;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;

import hu.otp.ticket.service.partner.client.PartnerClient;
import hu.otp.ticket.service.partner.client.model.EventDataDTO;
import hu.otp.ticket.service.partner.client.model.EventDetailsDataDTO;
import hu.otp.ticket.service.ticket.api.common.PartnerErrorMapper;
import hu.otp.ticket.service.ticket.api.exception.PartnerRejectedException;
import hu.otp.ticket.service.ticket.api.reservation.exception.ReservationError;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

@ExtendWith(MockitoExtension.class)
class EventQueryServiceImplTest {

    @Mock
    private PartnerClient partnerClient;

    @Mock
    private PartnerErrorMapper partnerErrorMapper;

    @InjectMocks
    private EventQueryServiceImpl eventQueryService;

    @Test
    void shouldQueryAllEventsFromPartner() {
        EventDataDTO mockEventData = new EventDataDTO();
        when(partnerClient.getEvents()).thenReturn(mockEventData);

        EventDataDTO result = eventQueryService.getAllEventsFromPartner();

        assertSame(mockEventData, result);
    }

    @Test
    void shouldQueryEventDetailsFromPartner() {
        Long eventId = 1L;
        EventDetailsDataDTO mockEventDetailsData = new EventDetailsDataDTO();
        when(partnerClient.getEvent(eventId)).thenReturn(mockEventDetailsData);

        EventDetailsDataDTO result = eventQueryService.getEvent(eventId);

        assertSame(mockEventDetailsData, result);
    }

    @Test
    void shouldThrowTheMappedErrorWhenPartnerRejectsTheEventQuery() {
        HttpClientErrorException partnerError = HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found",
                new HttpHeaders(), new byte[0], StandardCharsets.UTF_8);
        PartnerRejectedException mapped = new PartnerRejectedException(ReservationError.EVENT_NOT_EXISTS);
        when(partnerClient.getEvent(1L)).thenThrow(partnerError);
        when(partnerErrorMapper.translate(partnerError)).thenReturn(mapped);

        PartnerRejectedException thrown = assertThrows(PartnerRejectedException.class, () -> eventQueryService.getEvent(1L));

        assertSame(mapped, thrown);
    }

    @Test
    void shouldThrowTheMappedErrorWhenPartnerRejectsTheEventListQuery() {
        HttpClientErrorException partnerError = HttpClientErrorException.create(HttpStatus.UNAUTHORIZED, "Unauthorized",
                new HttpHeaders(), new byte[0], StandardCharsets.UTF_8);
        PartnerRejectedException mapped = new PartnerRejectedException(ReservationError.PARTNER_UNAUTHORIZED);
        when(partnerClient.getEvents()).thenThrow(partnerError);
        when(partnerErrorMapper.translate(partnerError)).thenReturn(mapped);

        PartnerRejectedException thrown = assertThrows(PartnerRejectedException.class,
                () -> eventQueryService.getAllEventsFromPartner());

        assertSame(mapped, thrown);
    }
}
