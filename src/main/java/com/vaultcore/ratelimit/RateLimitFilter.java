package com.vaultcore.ratelimit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vaultcore.audit.AuditActions;
import com.vaultcore.audit.AuditService;
import com.vaultcore.auth.AuthenticatedUser;
import com.vaultcore.common.exception.ApiError;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Limits two endpoints before any controller or database work happens:
 *   POST /api/auth/login  per client IP address   (stops one machine guessing many accounts)
 *   POST /api/transfers   per logged-in user      (stops a stolen token or a bug draining money fast)
 *   GET  /api/accounts/lookup  per logged-in user (stops guessing account numbers one by one)
 * Per-email login limiting lives in AuthService, because the email is inside the request body.
 *
 * Runs AFTER JwtAuthenticationFilter so the user is already known. Not a @Component: SecurityConfig
 * adds it to the chain itself, so it does not also run as a plain servlet filter.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private final RateLimiter limiter;
    private final RateLimitProperties properties;
    private final AuditService audit;
    private final ObjectMapper objectMapper;

    public RateLimitFilter(RateLimiter limiter, RateLimitProperties properties, AuditService audit,
                           ObjectMapper objectMapper) {
        this.limiter = limiter;
        this.properties = properties;
        this.audit = audit;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        RateLimitResult result = properties.enabled() ? check(request) : null;
        if (result != null && !result.allowed()) {
            reject(request, response, result);
            return;
        }
        chain.doFilter(request, response);
    }

    /** Returns null when the request is not one we limit. */
    private RateLimitResult check(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (HttpMethod.GET.matches(request.getMethod()) && "/api/accounts/lookup".equals(path)) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof AuthenticatedUser user) {
                return limiter.hit("lookup:user:" + user.userId(), properties.lookupPerUser(), properties.window());
            }
            return null;
        }
        if (!HttpMethod.POST.matches(request.getMethod())) {
            return null;
        }
        if ("/api/auth/login".equals(path)) {
            return limiter.hit("login:ip:" + request.getRemoteAddr(), properties.loginPerIp(), properties.window());
        }
        if ("/api/transfers".equals(path)) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof AuthenticatedUser user) {
                return limiter.hit("transfer:user:" + user.userId(), properties.transferPerUser(),
                        properties.window());
            }
            // Not logged in: let the security rules answer 401 instead of burning a counter.
        }
        return null;
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, RateLimitResult result)
            throws IOException {
        // Audit only the first rejection per window, otherwise an attacker could flood the audit table.
        if (result.firstRejection()) {
            audit.record(null, AuditActions.RATE_LIMITED, "ENDPOINT", request.getRequestURI(),
                    Map.of("limit", result.limit()));
        }
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(result.retryAfterSeconds()));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(),
                ApiError.of(HttpStatus.TOO_MANY_REQUESTS, "Too many requests, please retry later"));
    }
}
