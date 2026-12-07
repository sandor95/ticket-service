package hu.otp.ticket.service.ticketapi.client;

import java.net.http.HttpClient;
import java.text.DateFormat;
import java.time.Duration;

import hu.otp.ticket.service.ticket.api.client.ApiClient;
import hu.otp.trace.TraceIdRequestInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class TicketApiClientConfiguration {

    // NOTE: JDK HttpClient pinned to HTTP/1.1: its default attempts an HTTP/2 upgrade on plain HTTP, and
    // HttpURLConnection loses the body of a 401 to a streamed POST (the 10050 or 10051 of /reserve).
    // The read timeout is longer than ticket-api's longest request (7 remote calls of 40 s each).
    @Bean
    public ApiClient ticketApiConfigClient(@Value("${ticket-api.url}") String coreApiUrl,
                                           @Value("${ticket-api.connect-timeout:10s}") Duration connectTimeout,
                                           @Value("${ticket-api.read-timeout:300s}") Duration readTimeout) {
        DateFormat dateFormat = ApiClient.createDefaultDateFormat();
        JsonMapper mapper = ApiClient.createDefaultMapper(dateFormat);
        RestClient restClient = ApiClient.buildRestClientBuilder(mapper)
                                         .requestFactory(requestFactory(connectTimeout, readTimeout))
                                         .requestInterceptor(new TraceIdRequestInterceptor())
                                         .build();
        return new ApiClient(restClient, mapper, dateFormat).setBasePath(coreApiUrl);
    }

    static JdkClientHttpRequestFactory requestFactory(Duration connectTimeout, Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                                          .version(HttpClient.Version.HTTP_1_1)
                                          .connectTimeout(connectTimeout)
                                          .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);
        return requestFactory;
    }
}