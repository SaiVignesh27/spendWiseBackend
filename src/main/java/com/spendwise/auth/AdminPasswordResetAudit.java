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

    @Column(name = "client_ip", length = 45)
    private String clientIp;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected AdminPasswordResetAudit() {
    }

    public AdminPasswordResetAudit(UUID id, UUID adminUserId, UUID targetUserId, String clientIp, Instant createdAt) {
        this.id = id;
        this.adminUserId = adminUserId;
        this.targetUserId = targetUserId;
        this.clientIp = clientIp;
        this.createdAt = createdAt;
    }

    public UUID getAdminUserId() { return adminUserId; }
    public UUID getTargetUserId() { return targetUserId; }
    public String getClientIp() { return clientIp; }
    public Instant getCreatedAt() { return createdAt; }
}
