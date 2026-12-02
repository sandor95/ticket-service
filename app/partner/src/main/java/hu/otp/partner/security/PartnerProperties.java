package hu.otp.partner.security;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.MessageDigest;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configured callers of the partner API: the caller name mapped to its API key.
 */
@ConfigurationProperties(prefix = "partner")
public record PartnerProperties(Map<String, String> apiKeys) {

    public PartnerProperties {
        apiKeys = apiKeys == null ? Map.of() : Map.copyOf(apiKeys);
    }

    /**
     * Tells whether the key is the configured key of the named caller; the comparison takes constant time.
     */
    public boolean accepts(String name, String key) {
        if (name == null || key == null) {
            return false;
        }
        String expected = apiKeys.get(name);
        return expected != null && MessageDigest.isEqual(expected.getBytes(UTF_8), key.getBytes(UTF_8));
    }
}
