package com.spendwise.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "admin_password_reset_audits")
public class AdminPasswordResetAudit {
    @Id
    private UUID id;

    @Column(name = "admin_user_id", nullable = false)
    private UUID adminUserId;

    @Column(name = "target_user_id", nullable = false)
    private UUID targetUserId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected AdminPasswordResetAudit() {
    }

    public AdminPasswordResetAudit(UUID id, UUID adminUserId, UUID targetUserId, Instant createdAt) {
        this.id = id;
        this.adminUserId = adminUserId;
        this.targetUserId = targetUserId;
        this.createdAt = createdAt;
    }

    public UUID getAdminUserId() { return adminUserId; }
    public UUID getTargetUserId() { return targetUserId; }
    public Instant getCreatedAt() { return createdAt; }
}
