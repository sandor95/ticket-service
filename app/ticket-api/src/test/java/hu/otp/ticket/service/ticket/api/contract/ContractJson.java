package hu.otp.ticket.service.ticket.api.contract;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import org.skyscreamer.jsonassert.Customization;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.skyscreamer.jsonassert.comparator.CustomComparator;

final class ContractJson {

    private static final CustomComparator IGNORING_ERROR_ID = new CustomComparator(JSONCompareMode.NON_EXTENSIBLE,
            new Customization("id", (expected, actual) -> actual instanceof String));

    private ContractJson() {
    }

    static String read(String name) {
        try (InputStream stream = ContractJson.class.getResourceAsStream("/contract/ticket/" + name)) {
            if (stream == null) {
                throw new IllegalArgumentException("Missing contract file: " + name);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    static void assertMatches(String expectedJson, String actualJson) throws Exception {
        JSONAssert.assertEquals(expectedJson, actualJson, JSONCompareMode.NON_EXTENSIBLE);
    }

    static void assertMatchesIgnoringErrorId(String expectedJson, String actualJson) throws Exception {
        JSONAssert.assertEquals(expectedJson, actualJson, IGNORING_ERROR_ID);
    }
}
