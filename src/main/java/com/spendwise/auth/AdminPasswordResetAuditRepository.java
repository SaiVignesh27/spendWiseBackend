package com.spendwise.auth;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AdminPasswordResetAuditRepository extends JpaRepository<AdminPasswordResetAudit, UUID> {
}
