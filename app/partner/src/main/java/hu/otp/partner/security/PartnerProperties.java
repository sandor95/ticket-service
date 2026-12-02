package hu.otp.partner.security;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.MessageDigest;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "partner")
public record PartnerProperties(Map<String, String> apiKeys) {

    public PartnerProperties {
        apiKeys = apiKeys == null ? Map.of() : Map.copyOf(apiKeys);
    }

    public boolean accepts(String name, String key) {
        if (name == null || key == null) {
            return false;
        }
        String expected = apiKeys.get(name);
        return expected != null && MessageDigest.isEqual(expected.getBytes(UTF_8), key.getBytes(UTF_8));
    }
}
