package com.vekivo.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

/**
 * One access line per API call: method, route template, status and duration, with requestId and userId from MDC.
 * Request bodies and query strings are never logged.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLoggingFilter extends OncePerRequestFilter {
    private static final Logger LOG = LoggerFactory.getLogger(RequestLoggingFilter.class);
    public static final String REQUEST_ID_HEADER = "X-Request-Id";

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getRequestURI().startsWith("/actuator");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        long started = System.nanoTime();
        String requestId = UUID.randomUUID().toString();
        MDC.clear(); // nothing from an unlogged (actuator) request on this thread may carry over
        MDC.put("requestId", requestId);
        response.setHeader(REQUEST_ID_HEADER, requestId);
        boolean failed = true;
        try {
            chain.doFilter(request, response);
            failed = false;
        } catch (ServletException | IOException | RuntimeException ex) {
            // Thrown by a filter, outside ApiExceptionHandler's reach.
            LOG.error("request failed outside the controllers", ex);
            throw ex;
        } finally {
            // The container only sets 500 after this filter returns.
            int status = failed ? HttpServletResponse.SC_INTERNAL_SERVER_ERROR : response.getStatus();
            // The template groups /expenses/{id} into one series; absent when rejected before reaching a route.
            Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
            String route = pattern == null ? "UNMATCHED" : pattern.toString();
            // Path only: query strings can carry personal search text (e.g. expense names in ?q=).
            String path = request.getRequestURI();
            long durationMs = FlowLog.elapsedMs(started);
            LOG.atInfo()
                    .addKeyValue("method", request.getMethod())
                    .addKeyValue("route", route)
                    .addKeyValue("path", path)
                    .addKeyValue("status", status)
                    .addKeyValue("durationMs", durationMs)
                    .log("http method={} route={} path={} status={} durationMs={}",
                            request.getMethod(), route, path, status, durationMs);
            MDC.clear();
        }
    }
}
