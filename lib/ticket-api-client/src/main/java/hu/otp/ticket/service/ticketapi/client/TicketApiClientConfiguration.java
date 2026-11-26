package hu.otp.ticket.service.ticketapi.client;

import java.text.DateFormat;

import hu.otp.ticket.service.ticket.api.client.ApiClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class TicketApiClientConfiguration {

    /**
     * HTTP/1.1 through HttpURLConnection, as the RestTemplate-based client used before Spring Boot 4.
     * The RestClient default (JDK HttpClient) attempts an HTTP/2 upgrade on plain HTTP.
     */
    @Bean
    public ApiClient ticketApiConfigClient(@Value("${ticket-api.url}") String coreApiUrl) {
        DateFormat dateFormat = ApiClient.createDefaultDateFormat();
        JsonMapper mapper = ApiClient.createDefaultMapper(dateFormat);
        RestClient restClient = ApiClient.buildRestClientBuilder(mapper)
                                         .requestFactory(new SimpleClientHttpRequestFactory())
                                         .build();
        return new ApiClient(restClient, mapper, dateFormat).setBasePath(coreApiUrl);
    }
}