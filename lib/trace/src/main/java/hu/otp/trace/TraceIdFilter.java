package hu.otp.trace;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.filter.OncePerRequestFilter;

@Slf4j
public class TraceIdFilter extends OncePerRequestFilter {

    static final String ATTRIBUTE = TraceIdFilter.class.getName() + ".traceId";

    // NOTE: the error dispatch (Boot's /error) runs after the first dispatch has closed its scope; it reuses the id
    // stored in the request attribute
    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (request.getAttribute(ATTRIBUTE) instanceof String known) {
            redispatch(known, request, response, chain);
            return;
        }
        String id = TraceIds.accept(request.getHeader(TraceIds.HEADER));
        request.setAttribute(ATTRIBUTE, id);
        response.setHeader(TraceIds.HEADER, id);
        long start = System.nanoTime();
        try (TraceIds.Scope scope = TraceIds.open(id)) {
            try {
                chain.doFilter(request, response);
            } finally {
                log.debug("{} {} ended with status {} in {} ms", request.getMethod(), request.getRequestURI(),
                          response.getStatus(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            }
        }
    }

    private static void redispatch(String id, HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!response.containsHeader(TraceIds.HEADER)) {
            response.setHeader(TraceIds.HEADER, id);
        }
        try (TraceIds.Scope scope = TraceIds.open(id)) {
            chain.doFilter(request, response);
        }
    }
}
