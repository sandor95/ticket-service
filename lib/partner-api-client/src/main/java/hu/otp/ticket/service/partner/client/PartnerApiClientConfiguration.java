package hu.otp.ticket.service.partner.client;

import java.text.DateFormat;
import java.time.Duration;

import hu.otp.trace.TraceIdRequestInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class PartnerApiClientConfiguration {

    static final String API_NAME_HEADER = "x-api-name";

    static final String API_KEY_HEADER = "x-api-key";

    static final String API_NAME = "TICKET-API";

    // NOTE: HTTP/1.1 through HttpURLConnection, as the RestTemplate-based client used before Spring Boot 4.
    // The RestClient default (JDK HttpClient) attempts an HTTP/2 upgrade on plain HTTP.
    @Bean
    public ApiClient partnerApiConfigClient(@Value("${partner-api.url}") String partnerApiUrl,
                                            @Value("${partner-api.api-key}") String apiKey,
                                            @Value("${partner-api.connect-timeout:10s}") Duration connectTimeout,
                                            @Value("${partner-api.read-timeout:30s}") Duration readTimeout) {
        DateFormat dateFormat = ApiClient.createDefaultDateFormat();
        JsonMapper mapper = ApiClient.createDefaultMapper(dateFormat);
        RestClient restClient = ApiClient.buildRestClientBuilder(mapper)
                                         .requestFactory(requestFactory(connectTimeout, readTimeout))
                                         .requestInterceptor(new TraceIdRequestInterceptor())
                                         .defaultHeader(API_NAME_HEADER, API_NAME)
                                         .defaultHeader(API_KEY_HEADER, apiKey)
                                         .build();
        return new ApiClient(restClient, mapper, dateFormat).setBasePath(partnerApiUrl);
    }

    static SimpleClientHttpRequestFactory requestFactory(Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(connectTimeout);
        requestFactory.setReadTimeout(readTimeout);
        return requestFactory;
    }
}
