package in.healthpnexus.verification;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Gives every request an id, and serves /api/v1/... with the same handlers and security rules as
 * /api/.... It runs before security, so the rules see the rewritten path.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestFilter extends OncePerRequestFilter {
    static final String REQUEST_ID = "healthpnexus.requestId";
    static final String V1 = "healthpnexus.v1";
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String sent = request.getHeader("X-Request-Id");
        String id = sent != null && SAFE_ID.matcher(sent).matches()
                ? sent
                : "req_" + UUID.randomUUID().toString().replace("-", "");
        request.setAttribute(REQUEST_ID, id);
        response.setHeader("X-Request-Id", id);

        if (request.getRequestURI().startsWith("/api/v1/")) {
            request.setAttribute(V1, true);
            request = unversioned(request);
        }
        MDC.put("requestId", id);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove("requestId");
        }
    }

    private static HttpServletRequest unversioned(HttpServletRequest request) {
        return new HttpServletRequestWrapper(request) {
            @Override
            public String getRequestURI() {
                return strip(super.getRequestURI());
            }

            @Override
            public StringBuffer getRequestURL() {
                return new StringBuffer(strip(super.getRequestURL().toString()));
            }

            @Override
            public String getServletPath() {
                return strip(super.getServletPath());
            }

            private String strip(String path) {
                return path.replaceFirst("/api/v1/", "/api/");
            }
        };
    }
}
