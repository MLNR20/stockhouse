-- At most one ACTIVE truck per plate number, one ACTIVE line per product on an order, and one ACTIVE inventory
-- record per product. The services check these too; the indexes stop two requests arriving at the same moment.
--
-- Existing duplicates are resolved first. Rows are soft-deleted (is_active = false), never removed.

-- Trucks: keep the one with the most shipments (then the oldest) and move the other copies' shipments to it.
CREATE TEMPORARY TABLE truck_duplicates ON COMMIT DROP AS
SELECT id, keeper_id
FROM (
    SELECT t.id,
           FIRST_VALUE(t.id) OVER (
               PARTITION BY LOWER(TRIM(t.plate_number))
               ORDER BY (SELECT COUNT(*) FROM shipments s WHERE s.truck_id = t.id AND s.is_active) DESC,
                        t.created_at, t.id
           ) AS keeper_id
    FROM trucks t
    WHERE t.is_active
) ranked
WHERE id <> keeper_id;

UPDATE shipments s SET truck_id = d.keeper_id, updated_at = NOW()
FROM truck_duplicates d WHERE s.truck_id = d.id;

UPDATE trucks t SET is_active = FALSE, updated_at = NOW()
FROM truck_duplicates d WHERE t.id = d.id;

-- Order lines: keep the one changed most recently. Copies in the same unit at the same price are added to its
-- quantity; copies that differ are only switched off.
CREATE TEMPORARY TABLE line_duplicates ON COMMIT DROP AS
SELECT id, keeper_id
FROM (
    SELECT id,
           FIRST_VALUE(id) OVER (
               PARTITION BY order_id, product_id
               ORDER BY COALESCE(updated_at, created_at) DESC, id
           ) AS keeper_id
    FROM order_details
    WHERE is_active
) ranked
WHERE id <> keeper_id;

UPDATE order_details keeper SET quantity = keeper.quantity + extra.quantity, updated_at = NOW()
FROM (
    SELECT d.keeper_id, SUM(copy.quantity) AS quantity
    FROM line_duplicates d
    JOIN order_details copy ON copy.id = d.id
    JOIN order_details kept ON kept.id = d.keeper_id
    WHERE copy.how_sold_id IS NOT DISTINCT FROM kept.how_sold_id
      AND copy.sales_price = kept.sales_price
    GROUP BY d.keeper_id
) extra
WHERE keeper.id = extra.keeper_id;

UPDATE order_details o SET is_active = FALSE, updated_at = NOW()
FROM line_duplicates d WHERE o.id = d.id;

-- Inventory: keep the record holding the most and add the others' quantities (all in base units) to it.
CREATE TEMPORARY TABLE stock_duplicates ON COMMIT DROP AS
SELECT id, keeper_id
FROM (
    SELECT id,
           FIRST_VALUE(id) OVER (
               PARTITION BY product_id
               ORDER BY base_quantity DESC, COALESCE(updated_at, created_at) DESC, id
           ) AS keeper_id
    FROM inventory
    WHERE is_active
) ranked
WHERE id <> keeper_id;

UPDATE inventory keeper
SET base_quantity     = keeper.base_quantity + extra.quantity,
    minimum_threshold = GREATEST(keeper.minimum_threshold, extra.minimum),
    how_sold_id       = COALESCE(keeper.how_sold_id, extra.unit_id),
    updated_at        = NOW()
FROM (
    SELECT d.keeper_id,
           SUM(copy.base_quantity)     AS quantity,
           MAX(copy.minimum_threshold) AS minimum,
           (ARRAY_AGG(copy.how_sold_id) FILTER (WHERE copy.how_sold_id IS NOT NULL))[1] AS unit_id
    FROM stock_duplicates d
    JOIN inventory copy ON copy.id = d.id
    GROUP BY d.keeper_id
) extra
WHERE keeper.id = extra.keeper_id;

UPDATE inventory i SET is_active = FALSE, updated_at = NOW()
FROM stock_duplicates d WHERE i.id = d.id;

CREATE UNIQUE INDEX uq_trucks_active_plate ON trucks (LOWER(TRIM(plate_number))) WHERE is_active;
CREATE UNIQUE INDEX uq_order_details_active_product ON order_details (order_id, product_id) WHERE is_active;
CREATE UNIQUE INDEX uq_inventory_active_product ON inventory (product_id) WHERE is_active;
