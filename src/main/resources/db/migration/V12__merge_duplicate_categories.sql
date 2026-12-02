-- Merges duplicate categories: Dining -> Food, Healthcare -> Health, Utilities -> Bills (case-insensitive, trimmed).
-- Merged budgets (same user, month and canonical category) sum their limits and keep the canonical row's alert settings.

UPDATE expenses SET category = CASE lower(btrim(category))
        WHEN 'dining' THEN 'Food' WHEN 'food' THEN 'Food'
        WHEN 'healthcare' THEN 'Health' WHEN 'health' THEN 'Health'
        WHEN 'utilities' THEN 'Bills' WHEN 'bills' THEN 'Bills' END
WHERE lower(btrim(category)) IN ('dining', 'food', 'healthcare', 'health', 'utilities', 'bills')
  AND category <> CASE lower(btrim(category))
        WHEN 'dining' THEN 'Food' WHEN 'food' THEN 'Food'
        WHEN 'healthcare' THEN 'Health' WHEN 'health' THEN 'Health'
        WHEN 'utilities' THEN 'Bills' WHEN 'bills' THEN 'Bills' END;

-- One row per budget that belongs to a group; survivor = exact canonical row if present, else oldest.
CREATE TEMPORARY TABLE tmp_budget_merge ON COMMIT DROP AS
SELECT b.id, b.user_id, b.budget_month, b.amount, b.category AS old_category,
       CASE lower(btrim(b.category))
            WHEN 'dining' THEN 'Food' WHEN 'food' THEN 'Food'
            WHEN 'healthcare' THEN 'Health' WHEN 'health' THEN 'Health'
            WHEN 'utilities' THEN 'Bills' WHEN 'bills' THEN 'Bills' END AS canon
FROM budgets b
WHERE lower(btrim(b.category)) IN ('dining', 'food', 'healthcare', 'health', 'utilities', 'bills');

CREATE TEMPORARY TABLE tmp_budget_survivor ON COMMIT DROP AS
SELECT DISTINCT ON (user_id, budget_month, canon)
       id AS survivor_id, user_id, budget_month, canon,
       SUM(amount) OVER (PARTITION BY user_id, budget_month, canon) AS total
FROM tmp_budget_merge
ORDER BY user_id, budget_month, canon, (old_category = canon) DESC, id;

-- Alerts of removed rows go with them (budget_alerts.budget_id is ON DELETE CASCADE).
DELETE FROM budgets b
USING tmp_budget_merge m, tmp_budget_survivor s
WHERE b.id = m.id
  AND s.user_id = m.user_id AND s.budget_month = m.budget_month AND s.canon = m.canon
  AND b.id <> s.survivor_id;

UPDATE budgets b SET amount = s.total, category = s.canon
FROM tmp_budget_survivor s
WHERE b.id = s.survivor_id AND (b.amount <> s.total OR b.category <> s.canon);
