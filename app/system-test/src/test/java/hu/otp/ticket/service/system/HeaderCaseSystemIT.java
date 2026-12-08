package hu.otp.ticket.service.system;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

// NOTE: T-23: the user token header is matched whatever the case of its name, on a real Tomcat over HTTP/1.1
class HeaderCaseSystemIT extends SystemTestSupport {

    @Test
    void header1PurchaseWithCapitalizedTokenHeaderShouldSellTheSeat() {
        Answer answer = api.reserveWithTokenHeader(User.U2000, Data.E2, "X-User-Token").assertSuccess();

        String transactionId = answer.transactionId();
        assertEquals(List.of("->PENDING", "PENDING>HELD", "HELD>PAID", "PAID>CONFIRMED"), DATA.transitions(transactionId));
        assertEquals("PAID", DATA.payment(transactionId));
        assertEquals(transactionId, DATA.soldTo(Data.E2));
        invariants.assertAnswers(answer);
        invariants.assertAll();
    }
}
