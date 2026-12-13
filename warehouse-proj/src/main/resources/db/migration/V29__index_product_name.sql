-- The Products page can sort by name a page at a time; without this every page reads and sorts the whole table.
-- id is included because it breaks ties between equal names (see PaginationService).
--
-- Product ids need nothing new: products.id is the primary key, and every product_id column is already indexed.
CREATE INDEX idx_products_active_name ON products (name, id) WHERE is_active;
