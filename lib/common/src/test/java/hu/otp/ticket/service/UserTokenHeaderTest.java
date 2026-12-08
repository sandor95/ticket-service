package hu.otp.ticket.service;

import static hu.otp.ticket.service.Const.X_USER_TOKEN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Collections;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;

class UserTokenHeaderTest {

    private static final String TOKEN = "user-token-of-1000";

    @Test
    void shouldReadTheTokenOfOneLowerCaseLine() {
        UserTokenHeader header = UserTokenHeader.read(request(List.of(X_USER_TOKEN, "accept"), List.of(TOKEN)));

        assertEquals(UserTokenHeader.Status.PRESENT, header.status());
        assertEquals(TOKEN, header.token());
        assertFalse(header.isDuplicate());
    }

    @Test
    void shouldReportMissingWhenNoLineArrives() {
        UserTokenHeader header = UserTokenHeader.read(request(List.of("accept"), List.of()));

        assertEquals(UserTokenHeader.Status.MISSING, header.status());
        assertNull(header.token());
    }

    @Test
    void shouldIgnoreTheValueOfOneLineInAnotherCase() {
        UserTokenHeader header = UserTokenHeader.read(request(List.of("X-User-Token"), List.of(TOKEN)));

        assertEquals(UserTokenHeader.Status.MISSING, header.status());
        assertNull(header.token());
    }

    @Test
    void shouldReportDuplicateWhenTwoLinesArriveInAnyCase() {
        UserTokenHeader header = UserTokenHeader.read(request(List.of(X_USER_TOKEN), List.of(TOKEN, TOKEN)));

        assertEquals(UserTokenHeader.Status.DUPLICATE, header.status());
        assertNull(header.token());
        assertTrue(header.isDuplicate());
    }

    @Test
    void shouldKeepBlankValueForTheExistingBlankTokenPath() {
        UserTokenHeader header = UserTokenHeader.read(request(List.of(X_USER_TOKEN), List.of("")));

        assertEquals(UserTokenHeader.Status.PRESENT, header.status());
        assertEquals("", header.token());
    }

    @Test
    void shouldReportMissingWhenTheContainerHidesTheHeaders() {
        HttpServletRequest request = mock(HttpServletRequest.class);

        assertEquals(UserTokenHeader.Status.MISSING, UserTokenHeader.read(request).status());
    }

    @Test
    void shouldReportMissingWhenTheContainerHidesTheNames() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getHeaders(X_USER_TOKEN)).thenReturn(Collections.enumeration(List.of(TOKEN)));

        assertEquals(UserTokenHeader.Status.MISSING, UserTokenHeader.read(request).status());
    }

    @Test
    void shouldReturnTheTokenOrThrowTheGivenExceptionForDuplicate() throws Exception {
        IllegalStateException invalid = new IllegalStateException("invalid");
        UserTokenHeader present = UserTokenHeader.read(request(List.of(X_USER_TOKEN), List.of(TOKEN)));
        UserTokenHeader missing = UserTokenHeader.read(request(List.of(), List.of()));
        UserTokenHeader duplicate = UserTokenHeader.read(request(List.of(X_USER_TOKEN), List.of(TOKEN, "other")));

        assertEquals(TOKEN, present.tokenOr(() -> invalid));
        assertNull(missing.tokenOr(() -> invalid));
        assertSame(invalid, assertThrows(IllegalStateException.class, () -> duplicate.tokenOr(() -> invalid)));
    }

    private static HttpServletRequest request(List<String> names, List<String> tokenValues) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getHeaderNames()).thenReturn(Collections.enumeration(names));
        when(request.getHeaders(X_USER_TOKEN)).thenReturn(Collections.enumeration(tokenValues));
        return request;
    }
}
