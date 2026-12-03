package hu.otp.ticket.service.ticket.api.reservation;


import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.Duration;

import hu.otp.ticket.service.ticket.api.model.ReservationLock;
import hu.otp.ticket.service.ticket.api.persistentlayer.ReservationLockRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ReservationLockServiceImplTest {

    private static final long EVENT_ID = 1L;
    private static final Long USER_ID = 2L;
    private static final String TRANSACTION_ID = "my-lock-transaction";

    @Mock
    private ReservationLockRepository lockRepository;

    @InjectMocks
    private ReservationLockServiceImpl reservationLockService;

    @Test
    void shouldLockWhenLockNotExistsForUserAndEvent() {
        when(lockRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        ReservationLock result = reservationLockService.lock(EVENT_ID, USER_ID, TRANSACTION_ID);

        assertNotNull(result);
        assertEquals(EVENT_ID, result.getEventId());
        assertEquals(USER_ID, result.getUserId());
        assertEquals(TRANSACTION_ID, result.getTransactionId());
        assertNull(result.getCreatedAt(), "the database clock sets the creation time");

        verify(lockRepository, times(1)).save(any());
        verifyNoMoreInteractions(lockRepository);
    }

    @Test
    void shouldReleaseOnlyTheLockOwnedByTheTransaction() {
        ReservationLock lock = ReservationLock.builder()
                                              .eventId(EVENT_ID)
                                              .userId(USER_ID)
                                              .transactionId(TRANSACTION_ID)
                                              .build();
        when(lockRepository.deleteOwnedBy(TRANSACTION_ID)).thenReturn(1);

        reservationLockService.unlock(lock);

        verify(lockRepository).deleteOwnedBy(TRANSACTION_ID);
        verifyNoMoreInteractions(lockRepository);
    }

    @Test
    void shouldReleaseNothingWhenTheTransactionOwnsNoLock() {
        ReservationLock lock = ReservationLock.builder()
                                              .eventId(EVENT_ID)
                                              .userId(USER_ID)
                                              .transactionId(TRANSACTION_ID)
                                              .build();
        when(lockRepository.deleteOwnedBy(TRANSACTION_ID)).thenReturn(0);

        reservationLockService.unlock(lock);

        verify(lockRepository).deleteOwnedBy(TRANSACTION_ID);
        verifyNoMoreInteractions(lockRepository);
    }

    @Test
    void shouldReleaseLocksOlderThanTheMinimumAge() {
        when(lockRepository.deleteOlderThan(180L)).thenReturn(2);

        int released = reservationLockService.releaseStaleLocks(Duration.ofMinutes(3));

        assertEquals(2, released);
    }

    @Test
    void shouldReportNoReleaseWhenNoLockIsStale() {
        when(lockRepository.deleteOlderThan(180L)).thenReturn(0);

        int released = reservationLockService.releaseStaleLocks(Duration.ofMinutes(3));

        assertEquals(0, released);
    }
}
