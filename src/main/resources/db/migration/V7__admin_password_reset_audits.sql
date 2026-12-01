CREATE TABLE admin_password_reset_audits (
    id UUID PRIMARY KEY,
    admin_user_id UUID NOT NULL REFERENCES app_users(id),
    target_user_id UUID NOT NULL REFERENCES app_users(id),
    client_ip VARCHAR(45),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX ix_admin_password_reset_audits_target ON admin_password_reset_audits (target_user_id, created_at);
