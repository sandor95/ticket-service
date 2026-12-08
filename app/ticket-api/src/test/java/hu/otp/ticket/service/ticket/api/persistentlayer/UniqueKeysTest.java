package hu.otp.ticket.service.ticket.api.persistentlayer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.dao.DataIntegrityViolationException;

class UniqueKeysTest {

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {"UQ_EVENT_SEAT,true", "RESERVATION.UQ_EVENT_SEAT,true", "UQ_EVENT_USER,false",
                                             "RESERVATION.UQ_EVENT_USER,false", "XUQ_EVENT_SEAT,false", "null,false"})
    void shouldRecognizeTheKeyByTheConstraintName(String constraintName, boolean expected) {
        assertEquals(expected, UniqueKeys.isViolated(violation(constraintName), UniqueKeys.EVENT_SEAT));
    }

    @Test
    void shouldFindTheConstraintDeeperInTheCauseChain() {
        DataIntegrityViolationException wrapped = new DataIntegrityViolationException("commit failed",
                new IllegalStateException("flush", violation("RESERVATION_LOCK.UQ_EVENT_USER").getCause()));

        assertTrue(UniqueKeys.isViolated(wrapped, UniqueKeys.EVENT_USER));
    }

    @Test
    void shouldNotRecognizeViolationWithoutConstraint() {
        DataIntegrityViolationException tooLong = new DataIntegrityViolationException("Data too long for column 'SEAT_CODE'",
                new SQLException("Data too long", "22001", 1406));

        assertFalse(UniqueKeys.isViolated(tooLong, UniqueKeys.EVENT_SEAT));
    }

    @Test
    void shouldThrowExceptionWhenConstructorCalled() {
        assertThrows(UnsupportedOperationException.class, UniqueKeys::new);
    }

    static DataIntegrityViolationException violation(String constraintName) {
        SQLException duplicate = new SQLException("Duplicate entry", "23000", 1062);
        return new DataIntegrityViolationException("could not execute statement",
                new ConstraintViolationException("could not execute statement", duplicate, constraintName));
    }
}
