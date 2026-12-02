package hu.otp.partner.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

class PartnerPropertiesTest {

    private final PartnerProperties properties = new PartnerProperties(Map.of("TICKET-API", "secret-key"));

    @Test
    void shouldAcceptWhenKeyMatchesTheCallersKey() {
        assertTrue(properties.accepts("TICKET-API", "secret-key"));
    }

    @Test
    void shouldRejectWhenKeyDiffers() {
        assertFalse(properties.accepts("TICKET-API", "secret-kex"));
        assertFalse(properties.accepts("TICKET-API", "secret-key "));
        assertFalse(properties.accepts("TICKET-API", ""));
    }

    @Test
    void shouldRejectWhenCallerIsUnknown() {
        assertFalse(properties.accepts("OTHER-API", "secret-key"));
    }

    @Test
    void shouldRejectWhenNameOrKeyIsMissing() {
        assertFalse(properties.accepts(null, "secret-key"));
        assertFalse(properties.accepts("TICKET-API", null));
    }

    @Test
    void shouldRejectEverythingWhenNoCallerIsConfigured() {
        assertFalse(new PartnerProperties(null).accepts("TICKET-API", "secret-key"));
    }
}
