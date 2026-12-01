-- Enforces case-insensitive email uniqueness at the database level.
-- This migration does NOT delete or merge user rows. If it fails with "case-insensitive duplicate emails exist",
-- resolve the listed duplicates manually (merge or rename the accounts), then re-run the migration.

DO $$
DECLARE
    dup_list TEXT;
BEGIN
    SELECT string_agg(d.email || ' (' || d.n || ' rows)', ', ' ORDER BY d.email)
    INTO dup_list
    FROM (
        SELECT lower(email) AS email, count(*) AS n
        FROM app_users
        GROUP BY lower(email)
        HAVING count(*) > 1
    ) d;

    IF dup_list IS NOT NULL THEN
        RAISE EXCEPTION 'Cannot create uq_app_users_email_lower: case-insensitive duplicate emails exist: %. Resolve them manually, then re-run.', dup_list;
    END IF;
END $$;

CREATE UNIQUE INDEX uq_app_users_email_lower ON app_users (lower(email));
