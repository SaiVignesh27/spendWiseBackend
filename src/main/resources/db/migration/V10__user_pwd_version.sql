-- Incremented on every password change or admin reset. Access tokens carry it as "pv" and are rejected when it differs.
ALTER TABLE app_users ADD COLUMN pwd_version INTEGER NOT NULL DEFAULT 0;
