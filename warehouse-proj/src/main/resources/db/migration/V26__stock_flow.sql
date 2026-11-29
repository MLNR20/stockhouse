-- Stock now moves with orders and reorders, keeps a history, and its level is calculated.

-- Held stock: goods returned by a customer, not available to sell until resent or released.
ALTER TABLE inventory ADD COLUMN held_quantity INTEGER NOT NULL DEFAULT 0 CHECK (held_quantity >= 0);

-- Levels are calculated from the quantity and minimum: danger at half the minimum or less, warning up to the
-- minimum, otherwise in stock. Discontinued stays as it was set.
UPDATE inventory SET status = CASE
    WHEN status = 'DISCONTINUED' THEN 'DISCONTINUED'
    WHEN base_quantity::BIGINT * 2 <= minimum_threshold THEN 'DANGER'
    WHEN base_quantity <= minimum_threshold THEN 'WARNING'
    ELSE 'IN_STOCK'
END;

UPDATE notifications SET type = 'STOCK_WARNING' WHERE type = 'LOW_STOCK';
UPDATE notifications SET type = 'STOCK_DANGER' WHERE type = 'OUT_OF_STOCK';

-- Where each order's goods stand. Orders already shipped or delivered never had stock taken out, so changing them
-- must not add any back.
ALTER TABLE orders ADD COLUMN stock_state VARCHAR(20) NOT NULL DEFAULT 'NOT_TAKEN';
UPDATE orders SET stock_state = 'UNTRACKED' WHERE status IN ('SHIPPED', 'DELIVERED');

-- Base units taken from stock for a line, so exactly that amount comes back.
ALTER TABLE order_details ADD COLUMN base_quantity_taken INTEGER CHECK (base_quantity_taken >= 0);

CREATE TABLE stock_movements (
    id                UUID         PRIMARY KEY,
    inventory_id      UUID         NOT NULL REFERENCES inventory (id),
    type              VARCHAR(20)  NOT NULL,
    available_change  INTEGER      NOT NULL,
    held_change       INTEGER      NOT NULL,
    available_after   INTEGER      NOT NULL,
    held_after        INTEGER      NOT NULL,
    order_id          UUID         REFERENCES orders (id),
    reorder_id        UUID         REFERENCES reorders (id),
    performed_by      VARCHAR(256) NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL,
    updated_at        TIMESTAMPTZ,
    is_active         BOOLEAN      NOT NULL DEFAULT TRUE,
    version           BIGINT       NOT NULL DEFAULT 0
);
CREATE INDEX idx_stock_movements_inventory ON stock_movements (inventory_id, created_at DESC);
