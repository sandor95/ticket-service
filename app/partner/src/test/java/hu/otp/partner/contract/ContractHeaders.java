package hu.otp.partner.contract;

import org.springframework.http.HttpHeaders;

final class ContractHeaders {

    static final String NAME_HEADER = "x-api-name";

    static final String KEY_HEADER = "x-api-key";

    // as configured in src/test/resources/application.yml
    static final String CALLER = "TICKET-API";

    static final String KEY = "test-partner-key";

    private ContractHeaders() {
    }

    static HttpHeaders valid() {
        return with(CALLER, KEY);
    }

    static HttpHeaders with(String name, String key) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(NAME_HEADER, name);
        headers.add(KEY_HEADER, key);
        return headers;
    }
}
