package com.vekivo.common;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.vekivo.security.UserPrincipal;
import jakarta.servlet.FilterChain;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class ResponseCacheFilterTest {
    private static final String PATH = "/api/v1/users/me/expenses";

    private final AtomicLong clock = new AtomicLong();
    private final ResponseCacheFilter filter = new ResponseCacheFilter(Duration.ofSeconds(60), 1_000_000, clock::get);
    private final AtomicInteger loads = new AtomicInteger();
    private final FilterChain load = (request, response) -> {
        response.setContentType("application/json");
        response.getWriter().write("[" + loads.incrementAndGet() + "]");
    };
    private final UUID alice = UUID.randomUUID();

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void servesRepeatsFromMemoryUntilTheTtlPasses() throws Exception {
        assertEquals("[1]", get(alice, load));
        assertEquals("[1]", get(alice, load));
        clock.set(Duration.ofSeconds(60).toNanos());
        assertEquals("[2]", get(alice, load));
    }

    @Test
    void neverSharesEntriesBetweenUsers() throws Exception {
        assertEquals("[1]", get(alice, load));
        assertEquals("[2]", get(UUID.randomUUID(), load));
        assertEquals("[1]", get(alice, load));
    }

    @Test
    void aWriteClearsTheCacheButLoginDoesNot() throws Exception {
        get(alice, load);
        call("POST", "/api/v1/auth/login", (request, response) -> {});
        assertEquals("[1]", get(alice, load));
        call("DELETE", PATH + "/1", (request, response) -> {});
        assertEquals("[2]", get(alice, load));
    }

    @Test
    void aReadThatOverlapsAWriteIsNotStored() throws Exception {
        FilterChain writeDuringRead = (request, response) -> {
            load.doFilter(request, response);
            try {
                call("POST", PATH, (r, s) -> {});
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        };
        assertEquals("[1]", get(alice, writeDuringRead));
        assertEquals("[2]", get(alice, load));
    }

    @Test
    void readsDuringAWriteBypassTheCache() throws Exception {
        get(alice, load);
        call("PUT", PATH + "/1", (request, response) -> {
            try {
                assertEquals("[2]", get(alice, load));
                assertEquals("[3]", get(alice, load));
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        });
    }

    @Test
    void errorResponsesAreNotStored() throws Exception {
        get(alice, (request, response) -> ((jakarta.servlet.http.HttpServletResponse) response).setStatus(500));
        assertEquals("[1]", get(alice, load));
    }

    private String get(UUID userId, FilterChain chain) throws Exception {
        UserPrincipal principal = new UserPrincipal(userId, "A User", "user@example.test", "hash", "USER", true);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        return call("GET", PATH, chain);
    }

    private String call(String method, String path, FilterChain chain) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest(method, path), response, chain);
        return response.getContentAsString();
    }
}
