-- The API no longer records client IPs: behind a proxy the stored address was the proxy's, not the admin's.
ALTER TABLE admin_password_reset_audits DROP COLUMN client_ip;
