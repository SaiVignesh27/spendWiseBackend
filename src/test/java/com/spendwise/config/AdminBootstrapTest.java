package com.spendwise.config;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.spendwise.auth.RefreshTokenRepository;
import com.spendwise.user.User;
import com.spendwise.user.UserRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AdminBootstrapTest {
    @Mock
    private UserRepository users;
    @Mock
    private RefreshTokenRepository refreshTokens;
    @Mock
    private PasswordEncoder encoder;

    private AdminBootstrap bootstrap(String email, String password) {
        return new AdminBootstrap(users, refreshTokens, encoder, email, password, "SpendWise Admin");
    }

    @Test
    void failsLoudlyWhenTheAdminEmailBelongsToARegularUser() {
        User regular = new User(UUID.randomUUID(), "Regular", "admin@example.test", "hash", "USER", "ACTIVE");
        when(users.findByEmailIgnoreCase("admin@example.test")).thenReturn(Optional.of(regular));

        assertThrows(IllegalStateException.class,
                () -> bootstrap("admin@example.test", "Strong-pass1!").run());
        verify(users, never()).save(any());
    }

    @Test
    void replacesTheAdminPasswordAndEndsSessionsWhenTheEnvironmentChanged() {
        UUID adminId = UUID.randomUUID();
        User admin = new User(adminId, "Admin", "admin@example.test", "old-hash", "ADMIN", "ACTIVE");
        when(users.findByEmailIgnoreCase("admin@example.test")).thenReturn(Optional.of(admin));
        when(encoder.matches("Strong-pass1!", "old-hash")).thenReturn(false);
        when(encoder.encode("Strong-pass1!")).thenReturn("new-hash");

        bootstrap("admin@example.test", "Strong-pass1!").run();

        verify(users).save(admin);
        verify(refreshTokens).revokeAllByUserId(eq(adminId), any());
    }

    @Test
    void leavesAnAdminWithTheSamePasswordUntouched() {
        User admin = new User(UUID.randomUUID(), "Admin", "admin@example.test", "hash", "ADMIN", "ACTIVE");
        when(users.findByEmailIgnoreCase("admin@example.test")).thenReturn(Optional.of(admin));
        when(encoder.matches("Strong-pass1!", "hash")).thenReturn(true);

        bootstrap("admin@example.test", "Strong-pass1!").run();

        verify(users, never()).save(any());
        verify(refreshTokens, never()).revokeAllByUserId(any(), any());
    }
}
