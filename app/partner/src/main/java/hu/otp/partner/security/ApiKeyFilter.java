package hu.otp.partner.security;

import java.io.IOException;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates the caller by the headers {@code x-api-name} and {@code x-api-key}; the key is never logged.
 */
@Slf4j
@Component
@RequiredArgsConstructor(onConstructor = @__(@Autowired))
public class ApiKeyFilter extends OncePerRequestFilter {

    static final String NAME_HEADER = "x-api-name";

    static final String KEY_HEADER = "x-api-key";

    static final String UNAUTHORIZED_BODY = "{\"success\":false,\"errorCode\":90401}";

    private static final List<String> OPEN_PATHS = List.of("/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**", "/error");

    private static final AntPathMatcher MATCHER = new AntPathMatcher();

    private final PartnerProperties properties;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return OPEN_PATHS.stream().anyMatch(pattern -> MATCHER.match(pattern, path));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String name = request.getHeader(NAME_HEADER);
        if (properties.accepts(name, request.getHeader(KEY_HEADER))) {
            chain.doFilter(request, response);
            return;
        }
        log.warn("Rejected partner API call without valid credentials, caller name: {}, path: {}", name, request.getRequestURI());
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(UNAUTHORIZED_BODY);
    }
}
