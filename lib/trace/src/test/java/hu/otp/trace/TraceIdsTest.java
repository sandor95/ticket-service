package hu.otp.trace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;

class TraceIdsTest {

    private static final String SIXTY_FOUR = "a".repeat(64);

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @ParameterizedTest
    @ValueSource(strings = {"3f2b8c1e-9a4d-4e6f-8b7a-1c2d3e4f5a6b", "0123456789abcdef0123456789ABCDEF", "a", "trace.id_1-x"})
    void shouldKeepWellFormedId(String candidate) {
        assertEquals(candidate, TraceIds.accept(candidate));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "a b", "abc\r", "abc\ndef", "100%", "árvíztűrő"})
    void shouldReplaceMalformedIdWithNewUuid(String candidate) {
        String accepted = TraceIds.accept(candidate);

        assertNotEquals(candidate, accepted);
        assertEquals(accepted, UUID.fromString(accepted).toString());
    }

    @Test
    void shouldAcceptExactlySixtyFourCharacters() {
        assertEquals(SIXTY_FOUR, TraceIds.accept(SIXTY_FOUR));
        assertNotEquals(SIXTY_FOUR + "a", TraceIds.accept(SIXTY_FOUR + "a"));
    }

    @Test
    void shouldGenerateDifferentIds() {
        assertNotEquals(TraceIds.newId(), TraceIds.newId());
    }

    @Test
    void shouldPutIdAndRemoveItWhenThereWasNone() {
        try (TraceIds.Scope scope = TraceIds.open("t1")) {
            assertEquals("t1", TraceIds.current());
            assertEquals("t1", MDC.get(TraceIds.MDC_KEY));
        }

        assertNull(TraceIds.current());
    }

    @Test
    void shouldRestorePreviousIdOfNestedScope() {
        try (TraceIds.Scope outer = TraceIds.open("outer")) {
            try (TraceIds.Scope inner = TraceIds.open("inner")) {
                assertEquals("inner", TraceIds.current());
            }
            assertEquals("outer", TraceIds.current());
        }

        assertNull(TraceIds.current());
    }

    @Test
    void shouldRestorePreviousIdAfterException() {
        MDC.put(TraceIds.MDC_KEY, "caller");

        assertThrows(IllegalStateException.class, () -> {
            try (TraceIds.Scope scope = TraceIds.open("job")) {
                throw new IllegalStateException("job failed");
            }
        });

        assertEquals("caller", TraceIds.current());
    }
}
