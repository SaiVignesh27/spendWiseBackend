package com.spendwise.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Limits POST attempts per client IP and endpoint on the public auth routes. Runs before Spring Security and bcrypt. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class AuthRateLimitFilter extends OncePerRequestFilter {
    private static final Set<String> LIMITED_PATHS =
            Set.of("/api/v1/auth/login", "/api/v1/auth/signup", "/api/v1/auth/refresh");

    private final AuthRateLimiter limiter;
    private final boolean trustForwardedFor;
    private final ObjectMapper objectMapper;

    public AuthRateLimitFilter(@Value("${app.rate-limit.auth.max-attempts:10}") int maxAttempts,
                               @Value("${app.rate-limit.auth.window-seconds:60}") long windowSeconds,
                               @Value("${app.rate-limit.auth.trust-forwarded-for:false}") boolean trustForwardedFor,
                               ObjectMapper objectMapper) {
        this.limiter = new AuthRateLimiter(maxAttempts, Duration.ofSeconds(windowSeconds), Clock.systemUTC());
        this.trustForwardedFor = trustForwardedFor;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod()) || !LIMITED_PATHS.contains(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        AuthRateLimiter.Decision decision = limiter.tryAcquire(request.getRequestURI() + " " + clientIp(request));
        if (decision.allowed()) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", String.valueOf(decision.retryAfterSeconds()));
        response.setContentType("application/json");
        response.getWriter().write(objectMapper.writeValueAsString(Map.of("timestamp", Instant.now(), "status", 429,
                "message", "Too many attempts. Try again later.")));
    }

    private String clientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        if (!trustForwardedFor) {
            return remote;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded == null || forwarded.isBlank()) {
            return remote;
        }
        // Only the rightmost entry is appended by the trusted proxy; leftmost entries are client-supplied.
        String[] hops = forwarded.split(",");
        String last = hops[hops.length - 1].trim();
        return last.isEmpty() ? remote : last;
    }
}
