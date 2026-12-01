package com.spendwise.config;

import com.spendwise.auth.PasswordPolicy;
import com.spendwise.auth.RefreshTokenRepository;
import com.spendwise.user.User;
import com.spendwise.user.UserRepository;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Makes sure the admin account from APP_ADMIN_EMAIL / APP_ADMIN_PASSWORD exists at startup.
 * The environment is the source of truth for that account: if the stored password differs from
 * APP_ADMIN_PASSWORD it is replaced and the admin's sessions end. Every outcome is logged or fails startup.
 */
@Component
public class AdminBootstrap implements CommandLineRunner {
    private static final Logger LOG = LoggerFactory.getLogger(AdminBootstrap.class);

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final String email;
    private final String password;
    private final String fullName;

    public AdminBootstrap(UserRepository users, RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder,
                          @Value("${APP_ADMIN_EMAIL:}") String email,
                          @Value("${APP_ADMIN_PASSWORD:}") String password,
                          @Value("${APP_ADMIN_NAME:SpendWise Admin}") String fullName) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.email = email.trim().toLowerCase();
        this.password = password;
        this.fullName = fullName;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (email.isBlank() && password.isBlank()) return;
        if (email.isBlank() || password.isBlank()) {
            throw new IllegalStateException("Set both APP_ADMIN_EMAIL and APP_ADMIN_PASSWORD");
        }
        if (!PasswordPolicy.isValid(password)) {
            throw new IllegalStateException("APP_ADMIN_PASSWORD: " + PasswordPolicy.MESSAGE);
        }
        var existing = users.findByEmailIgnoreCase(email);
        if (existing.isEmpty()) {
            users.save(new User(UUID.randomUUID(), fullName, email, passwordEncoder.encode(password), "ADMIN", "ACTIVE"));
            LOG.info("admin bootstrap: created the admin account from APP_ADMIN_EMAIL");
            return;
        }
        User admin = existing.get();
        if (!"ADMIN".equals(admin.getRole())) {
            // Failing loudly here: silently skipping would leave the deployment with no working admin.
            throw new IllegalStateException("APP_ADMIN_EMAIL belongs to a regular user account. "
                    + "Use an email that no regular user has, or remove that account first.");
        }
        if (!passwordEncoder.matches(password, admin.getPasswordHash())) {
            admin.changePasswordHash(passwordEncoder.encode(password));
            users.save(admin);
            refreshTokens.revokeAllByUserId(admin.getId(), Instant.now());
            LOG.warn("admin bootstrap: admin password replaced from APP_ADMIN_PASSWORD; the admin's sessions were ended");
        }
    }
}
