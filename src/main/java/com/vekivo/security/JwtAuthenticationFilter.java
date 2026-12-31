package com.vekivo.security;

import com.vekivo.user.User;
import com.vekivo.user.UserRepository;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private static final Logger LOG = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    /**
     * The database is a network round trip away, so each user lookup costs ~0.5s. A loaded user is reused
     * for at most this long: a deactivation or password change takes effect within this window.
     */
    static final long USER_CACHE_NANOS = 10_000_000_000L;
    private static final int USER_CACHE_MAX = 10_000;

    private record Cached(User user, long expiresAt) {}

    private final JwtService jwtService;
    private final UserRepository users;
    private final LongSupplier nanoTime;
    private final ConcurrentHashMap<UUID, Cached> cache = new ConcurrentHashMap<>();

    @Autowired
    public JwtAuthenticationFilter(JwtService jwtService, UserRepository users) {
        this(jwtService, users, System::nanoTime);
    }

    JwtAuthenticationFilter(JwtService jwtService, UserRepository users, LongSupplier nanoTime) {
        this.jwtService = jwtService;
        this.users = users;
        this.nanoTime = nanoTime;
    }

    private Optional<User> loadUser(UUID id) {
        long now = nanoTime.getAsLong();
        Cached hit = cache.get(id);
        if (hit != null && now - hit.expiresAt() < 0) {
            return Optional.of(hit.user());
        }
        Optional<User> user = users.findById(id);
        if (user.isPresent()) {
            if (cache.size() >= USER_CACHE_MAX) {
                cache.clear(); // shortcut: crude bound, fine at this scale; use a real cache if users grow past it
            }
            cache.put(id, new Cached(user.get(), now + USER_CACHE_NANOS));
        } else {
            cache.remove(id);
        }
        return user;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            try {
                JwtService.AccessClaims claims = jwtService.parse(header.substring(7));
                Optional<User> user = loadUser(claims.userId());
                if (user.isPresent() && "ACTIVE".equals(user.get().getStatus())
                        && user.get().getPwdVersion() == claims.pwdVersion()) {
                    UserPrincipal principal = UserPrincipal.from(user.get());
                    SecurityContextHolder.getContext().setAuthentication(
                            new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
                    MDC.put("userId", principal.id().toString());
                } else {
                    LOG.warn("auth rejected: account missing, inactive, or token predates a password change");
                }
            } catch (JwtException | IllegalArgumentException ex) {
                LOG.warn("auth rejected: invalid access token ({})", ex.getClass().getSimpleName());
                SecurityContextHolder.clearContext();
            }
        }
        filterChain.doFilter(request, response);
    }
}
