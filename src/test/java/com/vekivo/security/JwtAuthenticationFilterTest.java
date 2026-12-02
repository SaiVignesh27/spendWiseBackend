package com.vekivo.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vekivo.user.User;
import com.vekivo.user.UserRepository;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

class JwtAuthenticationFilterTest {
    private static final String KEY = "dGVzdC1vbmx5LWtleS1kby1ub3QtdXNlLWZvci1wcm9kdWN0aW9uLTEyMzQ1Njc4OTA=";
    private static final SecretKey SIGNING_KEY = Keys.hmacShaKeyFor(Decoders.BASE64.decode(KEY));

    private final JwtService jwtService = new JwtService(KEY, 15);
    private final UserRepository users = mock(UserRepository.class);
    private final AtomicLong clock = new AtomicLong();
    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwtService, users, clock::get);

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void acceptsTokenIssuedAfterTheCurrentPasswordVersion() {
        User user = activeUser();
        user.changePasswordHash("new-hash"); // version 1
        String token = jwtService.createAccessToken(user);
        when(users.findById(user.getId())).thenReturn(Optional.of(user));

        assertEquals(user.getId(), authenticatedUserId(token));
    }

    @Test
    void rejectsTokenIssuedBeforeAPasswordChange() {
        User user = activeUser();
        String staleToken = jwtService.createAccessToken(user); // version 0
        user.changePasswordHash("new-hash");                    // version 1
        when(users.findById(user.getId())).thenReturn(Optional.of(user));

        assertNull(authenticatedUserId(staleToken));
    }

    @Test
    void rejectsTokenWithoutPasswordVersionClaim() {
        User user = activeUser();
        String token = Jwts.builder().subject(user.getId().toString())
                .issuer(JwtService.ISSUER)
                .audience().add(JwtService.AUDIENCE).and()
                .claim("typ", "access")
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(SIGNING_KEY).compact();
        when(users.findById(user.getId())).thenReturn(Optional.of(user));

        assertNull(authenticatedUserId(token));
    }

    @Test
    void reusesTheLoadedUserWithinTheTtlThenSeesDeactivation() {
        User user = activeUser();
        String token = jwtService.createAccessToken(user);
        when(users.findById(user.getId())).thenReturn(Optional.of(user));

        assertEquals(user.getId(), authenticatedUserId(token));
        User deactivated = new User(user.getId(), "A User", "user@example.test", "hash", "USER", "INACTIVE");
        when(users.findById(user.getId())).thenReturn(Optional.of(deactivated));
        clock.set(JwtAuthenticationFilter.USER_CACHE_NANOS - 1);
        SecurityContextHolder.clearContext();
        assertEquals(user.getId(), authenticatedUserId(token)); // still cached
        verify(users, times(1)).findById(user.getId());

        clock.set(JwtAuthenticationFilter.USER_CACHE_NANOS);
        SecurityContextHolder.clearContext();
        assertNull(authenticatedUserId(token)); // reloaded: deactivation now applies
        verify(users, times(2)).findById(user.getId());
    }

    private UUID authenticatedUserId(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + token);
        try {
            filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth == null ? null : ((UserPrincipal) auth.getPrincipal()).id();
    }

    private static User activeUser() {
        return new User(UUID.randomUUID(), "A User", "user@example.test", "hash", "USER", "ACTIVE");
    }
}
