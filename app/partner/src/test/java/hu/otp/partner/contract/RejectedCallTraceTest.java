package hu.otp.partner.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.util.List;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import hu.otp.partner.query.EventConverter;
import hu.otp.partner.query.EventMapperImpl;
import hu.otp.partner.query.EventQueryController;
import hu.otp.partner.query.EventQueryService;
import hu.otp.partner.security.ApiKeyFilter;
import hu.otp.partner.security.PartnerProperties;
import hu.otp.trace.TraceIds;
import hu.otp.trace.TraceWebConfiguration;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

// NOTE: the trace filter must run before the API key filter, so a rejected call is logged with its trace id
@WebMvcTest(controllers = EventQueryController.class)
@EnableConfigurationProperties(PartnerProperties.class)
@Import({EventConverter.class, EventMapperImpl.class, ApiKeyFilter.class, TraceWebConfiguration.class})
class RejectedCallTraceTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private EventQueryService queryService;

    @Test
    void shouldLogRejectedCallWithTraceIdOfRequest() throws Exception {
        HttpHeaders headers = ContractHeaders.with(ContractHeaders.CALLER, "wrong-key");
        headers.set(TraceIds.HEADER, "rejected-call-id");
        Logger logger = (Logger) LoggerFactory.getLogger(ApiKeyFilter.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        MockHttpServletResponse response;
        try {
            response = mockMvc.perform(get("/getEvents").headers(headers)).andReturn().getResponse();
        } finally {
            logger.detachAppender(appender);
        }

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        assertEquals("rejected-call-id", response.getHeader(TraceIds.HEADER));
        List<ILoggingEvent> events = appender.list;
        assertEquals(1, events.size());
        assertEquals("rejected-call-id", events.getFirst().getMDCPropertyMap().get(TraceIds.MDC_KEY));
    }
}
