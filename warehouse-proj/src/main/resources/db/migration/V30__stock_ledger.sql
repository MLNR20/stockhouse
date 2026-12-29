-- One row for each order line that ships: what was sold, what left and what remained.
CREATE TABLE stock_ledger (
    id               UUID          PRIMARY KEY,
    product_id       UUID          NOT NULL REFERENCES products (id),
    order_id         UUID          NOT NULL REFERENCES orders (id),
    status           VARCHAR(20)   NOT NULL,
    amount           NUMERIC(19, 2) NOT NULL,
    units_sold       INTEGER       NOT NULL,
    sold_as          VARCHAR(100),
    units_shipped    INTEGER       NOT NULL,
    remaining_units  INTEGER       NOT NULL,
    created_at       TIMESTAMPTZ   NOT NULL,
    updated_at       TIMESTAMPTZ,
    is_active        BOOLEAN       NOT NULL DEFAULT TRUE,
    version          BIGINT        NOT NULL DEFAULT 0
);
CREATE INDEX idx_stock_ledger_order ON stock_ledger (order_id);
CREATE INDEX idx_stock_ledger_created ON stock_ledger (created_at DESC);

-- The page goes to every role that already has the Inventory page. Other roles can be given it under Page Assignment.
INSERT INTO role_pages (role_id, page_path)
SELECT role_id, '/stock-ledger' FROM role_pages WHERE page_path = '/inventory';
