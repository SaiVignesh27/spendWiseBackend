package com.vekivo.common;

import com.vekivo.security.UserPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.function.LongSupplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * In-memory cache of authenticated JSON GET responses, keyed by user id, path and query string.
 * Any write clears it. It runs after Spring Security (order -100), so authentication, authorization,
 * CORS and security headers apply to cache hits as to any other response.
 *
 * <p>shortcut: one cache per instance and writes clear all of it; use a shared cache with finer
 * invalidation when the API runs on more than one instance or writes become frequent.
 */
@Component
@Order(0)
public class ResponseCacheFilter extends OncePerRequestFilter {
    private record Entry(byte[] body, String contentType, Object route, long expiresAt) {}

    private final long ttlNanos;
    private final long maxBytes;
    private final LongSupplier nanoTime;

    // All guarded by "this".
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>(64, 0.75f, true);
    private long bytes;
    private long generation;
    private int writesInFlight;

    @Autowired
    public ResponseCacheFilter(@Value("${app.response-cache.ttl-seconds:60}") long ttlSeconds,
                               @Value("${app.response-cache.max-bytes:33554432}") long maxBytes) {
        this(Duration.ofSeconds(ttlSeconds), maxBytes, System::nanoTime);
    }

    ResponseCacheFilter(Duration ttl, long maxBytes, LongSupplier nanoTime) {
        this.ttlNanos = ttl.toNanos();
        this.maxBytes = maxBytes;
        this.nanoTime = nanoTime;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return switch (request.getMethod()) {
            case "GET" -> !path.startsWith("/api/v1/") || path.startsWith("/api/v1/auth/")
                    || path.startsWith("/api/v1/users/me/reports/");
            case "HEAD", "OPTIONS" -> true;
            // These only touch refresh tokens, which no cached response shows.
            default -> path.equals("/api/v1/auth/login") || path.equals("/api/v1/auth/refresh")
                    || path.equals("/api/v1/auth/logout");
        };
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (!"GET".equals(request.getMethod())) {
            // Cleared before and after: the client can receive the write's response before this method returns.
            writeBoundary(1);
            try {
                chain.doFilter(request, response);
            } finally {
                writeBoundary(-1);
            }
            return;
        }

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UserPrincipal user)) {
            chain.doFilter(request, response);
            return;
        }
        String key = user.id() + " " + request.getRequestURI() + "?" + request.getQueryString();
        Entry hit;
        long seen;
        synchronized (this) {
            hit = writesInFlight == 0 ? entries.get(key) : null;
            seen = generation;
        }
        if (hit != null && nanoTime.getAsLong() - hit.expiresAt() < 0) {
            // A hit never reaches the DispatcherServlet, so hand the access log its route template.
            request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, hit.route());
            response.setStatus(HttpServletResponse.SC_OK);
            response.setContentType(hit.contentType());
            response.setContentLength(hit.body().length);
            response.getOutputStream().write(hit.body());
            return;
        }

        ContentCachingResponseWrapper wrapper = new ContentCachingResponseWrapper(response);
        chain.doFilter(request, wrapper);
        String type = wrapper.getContentType();
        if (wrapper.getStatus() == HttpServletResponse.SC_OK && type != null && type.startsWith("application/json")) {
            store(key, new Entry(wrapper.getContentAsByteArray(), type,
                    request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE),
                    nanoTime.getAsLong() + ttlNanos), seen);
        }
        wrapper.copyBodyToResponse();
    }

    private synchronized void writeBoundary(int delta) {
        writesInFlight += delta;
        generation++;
        entries.clear();
        bytes = 0;
    }

    /** Skips anything read while a write happened, so stale data is never stored. */
    private synchronized void store(String key, Entry entry, long seenGeneration) {
        long size = size(key, entry);
        if (writesInFlight != 0 || generation != seenGeneration || size > maxBytes) return;
        Entry old = entries.put(key, entry);
        bytes += size - (old == null ? 0 : size(key, old));
        for (Iterator<java.util.Map.Entry<String, Entry>> it = entries.entrySet().iterator(); bytes > maxBytes; ) {
            var eldest = it.next();
            bytes -= size(eldest.getKey(), eldest.getValue());
            it.remove();
        }
    }

    private static long size(String key, Entry entry) {
        return entry.body().length + 2L * key.length();
    }
}
