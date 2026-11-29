package com.example.warehouse_proj.stock;

import java.util.UUID;

/** What caused a stock change: an order, a reorder, or (neither) a person editing the record. */
public record StockSource(UUID orderId, UUID reorderId) {

    public static final StockSource HAND = new StockSource(null, null);

    public static StockSource order(UUID orderId) {
        return new StockSource(orderId, null);
    }

    public static StockSource reorder(UUID reorderId) {
        return new StockSource(null, reorderId);
    }
}
