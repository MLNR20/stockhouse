-- Units get a place in a hierarchy: level 1 is the highest (e.g. Pallet), 5 the lowest (e.g. Each). A conversion
-- goes from a higher unit to a lower one, so conversions can no longer loop, and each unit has at most one active
-- conversion per product (and one for all products), so a result can no longer depend on which row is read first.
--
-- Existing conversions that break these rules are soft-deleted first (is_active = false), never removed.

ALTER TABLE how_sold ADD COLUMN level INTEGER;

-- 1. Duplicates: keep the one changed most recently.
UPDATE how_sold_conversions c SET is_active = FALSE, updated_at = NOW()
FROM (
    SELECT id,
           ROW_NUMBER() OVER (
               PARTITION BY parent_how_sold_id, product_id
               ORDER BY COALESCE(updated_at, created_at) DESC, id
           ) AS place
    FROM how_sold_conversions
    WHERE is_active
) ranked
WHERE c.id = ranked.id AND ranked.place > 1;

-- 2. Loops: take the conversions one at a time (those where the larger unit holds at least one of the smaller
--    first, then the oldest) and switch off any that would lead back to where it started.
CREATE TEMPORARY TABLE kept_conversions (parent_id UUID, child_id UUID) ON COMMIT DROP;

DO $$
DECLARE
    candidate RECORD;
BEGIN
    FOR candidate IN
        SELECT id, parent_how_sold_id, child_how_sold_id
        FROM how_sold_conversions
        WHERE is_active
        ORDER BY (unit_conversion >= 1) DESC, created_at, id
    LOOP
        IF EXISTS (
            WITH RECURSIVE below (id) AS (
                SELECT candidate.child_how_sold_id
                UNION
                SELECT k.child_id FROM kept_conversions k JOIN below b ON k.parent_id = b.id
            )
            SELECT 1 FROM below WHERE id = candidate.parent_how_sold_id
        ) THEN
            UPDATE how_sold_conversions SET is_active = FALSE, updated_at = NOW() WHERE id = candidate.id;
        ELSE
            INSERT INTO kept_conversions VALUES (candidate.parent_how_sold_id, candidate.child_how_sold_id);
        END IF;
    END LOOP;
END $$;

-- 3. Starting levels come from what is left: a unit that converts into nothing is 5, and every step up its longest
--    chain is one level higher, stopping at 1. They can be changed on the Units of Measure page.
WITH RECURSIVE depth (id, steps) AS (
    SELECT id, 0 FROM how_sold
    UNION
    SELECT c.parent_how_sold_id, d.steps + 1
    FROM how_sold_conversions c
    JOIN depth d ON d.id = c.child_how_sold_id
    WHERE c.is_active AND d.steps < 4
)
UPDATE how_sold u SET level = 5 - longest.steps
FROM (SELECT id, MAX(steps) AS steps FROM depth GROUP BY id) longest
WHERE u.id = longest.id;

-- A chain of more than five units cannot fit: switch off the steps that no longer go downwards.
UPDATE how_sold_conversions c SET is_active = FALSE, updated_at = NOW()
FROM how_sold parent, how_sold child
WHERE c.is_active
  AND parent.id = c.parent_how_sold_id
  AND child.id = c.child_how_sold_id
  AND parent.level >= child.level;

ALTER TABLE how_sold ALTER COLUMN level SET NOT NULL;
ALTER TABLE how_sold ADD CONSTRAINT chk_how_sold_level CHECK (level BETWEEN 1 AND 5);

CREATE UNIQUE INDEX uq_conversions_active_general
    ON how_sold_conversions (parent_how_sold_id) WHERE is_active AND product_id IS NULL;
CREATE UNIQUE INDEX uq_conversions_active_product
    ON how_sold_conversions (parent_how_sold_id, product_id) WHERE is_active AND product_id IS NOT NULL;
