package com.spendwise.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "app_users")
public class User {
    @Id
    private UUID id;

    @Column(name = "full_name", nullable = false, length = 100)
    private String fullName;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(nullable = false, length = 20)
    private String role;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "pwd_version", nullable = false)
    private int pwdVersion;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    protected User() {
    }

    public User(UUID id, String fullName, String email, String passwordHash, String role, String status) {
        this.id = id;
        this.fullName = fullName;
        this.email = email;
        this.passwordHash = passwordHash;
        this.role = role;
        this.status = status;
    }

    public UUID getId() { return id; }
    public String getFullName() { return fullName; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public String getRole() { return role; }
    public String getStatus() { return status; }
    public int getPwdVersion() { return pwdVersion; }
    public Instant getCreatedAt() { return createdAt; }
    /** Replaces the hash and bumps pwdVersion, which invalidates access tokens issued before this change. */
    public void changePasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
        this.pwdVersion++;
    }
    public void updateProfile(String fullName, String email) {
        this.fullName = fullName;
        this.email = email;
    }
    public void updateStatus(String status) {
        this.status = status;
    }
}
