-- Enforces the payment method and platform values the app already accepts (ExpenseService, PaymentFilter).
-- This migration does NOT delete or alter rows. If it fails, fix the listed rows manually, then re-run.

DO $$
DECLARE
    bad_method TEXT;
    bad_platform TEXT;
BEGIN
    SELECT string_agg(format('id=%s payment_method=%s', id, payment_method), ', ' ORDER BY id)
    INTO bad_method
    FROM (
        SELECT id, payment_method FROM expenses
        WHERE payment_method NOT IN ('CASH', 'CARD', 'UPI', 'BANK_TRANSFER')
        ORDER BY id LIMIT 20
    ) m;

    IF bad_method IS NOT NULL THEN
        RAISE EXCEPTION 'Cannot create ck_expenses_payment_method: rows with unsupported payment_method (first 20): %. Fix them manually, then re-run.', bad_method;
    END IF;

    SELECT string_agg(format('id=%s payment_method=%s payment_platform=%s', id, payment_method, payment_platform), ', ' ORDER BY id)
    INTO bad_platform
    FROM (
        SELECT id, payment_method, payment_platform FROM expenses
        WHERE payment_platform IS NOT NULL
          AND (payment_method <> 'UPI'
               OR payment_platform NOT IN ('GOOGLE_PAY', 'PHONEPE', 'PAYTM', 'BHIM', 'AMAZON_PAY', 'OTHER'))
        ORDER BY id LIMIT 20
    ) p;

    IF bad_platform IS NOT NULL THEN
        RAISE EXCEPTION 'Cannot create ck_expenses_payment_platform: rows with invalid payment_platform (first 20): %. Fix them manually, then re-run.', bad_platform;
    END IF;
END $$;

ALTER TABLE expenses
    ADD CONSTRAINT ck_expenses_payment_method
        CHECK (payment_method IN ('CASH', 'CARD', 'UPI', 'BANK_TRANSFER')),
    ADD CONSTRAINT ck_expenses_payment_platform
        CHECK (payment_platform IS NULL
               OR (payment_method = 'UPI'
                   AND payment_platform IN ('GOOGLE_PAY', 'PHONEPE', 'PAYTM', 'BHIM', 'AMAZON_PAY', 'OTHER')));
