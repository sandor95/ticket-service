package hu.otp.ticket.service.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;

// NOTE: ADR-0013 on a real Tomcat over HTTP/1.1: only one lower-case user token header line is read
class HeaderCaseSystemIT extends SystemTestSupport {

    @Test
    void header1PurchaseWithCapitalizedTokenHeaderShouldBeAnsweredAsMissingToken() {
        Answer answer = api.reserveWithTokenHeaders(User.U2000, Data.E2, "X-User-Token").assertError(401, 10050);

        assertNothingStored(answer);
    }

    @Test
    void header2PurchaseWithRepeatedTokenHeaderShouldBeAnsweredAsInvalidToken() {
        Answer answer = api.reserveWithTokenHeaders(User.U2000, Data.E2, "x-user-token", "x-user-token")
                           .assertError(401, 10051);

        assertNothingStored(answer);
    }

    private void assertNothingStored(Answer answer) {
        assertNull(answer.transactionId());
        assertEquals(List.of(), DATA.transactions(2000));
        invariants.assertAll();
    }
}
