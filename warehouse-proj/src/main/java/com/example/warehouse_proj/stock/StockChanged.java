package com.example.warehouse_proj.stock;

import com.example.warehouse_proj.inventory.Inventory;
import com.example.warehouse_proj.inventory.InventoryStatus;

import java.util.UUID;

/**
 * A record's stock or level changed. Published by StockService; also the message pushed to open screens.
 *
 * @param previousStatus null for a record that has just been created
 */
public record StockChanged(
        UUID inventoryId,
        UUID productId,
        String productName,
        int available,
        int held,
        int minimum,
        InventoryStatus status,
        InventoryStatus previousStatus) {

    static StockChanged of(Inventory record, InventoryStatus previous) {
        return new StockChanged(record.getId(), record.getProduct().getId(), record.getProduct().getName(),
                record.getBaseQuantity(), record.getHeldQuantity(), record.getMinimumThreshold(), record.getStatus(),
                previous);
    }

    /** Whether the level dropped: in stock to warning or danger, or warning to danger. */
    public boolean gotWorse() {
        return severity(status) > severity(previousStatus);
    }

    private static int severity(InventoryStatus status) {
        if (status == InventoryStatus.DANGER) {
            return 2;
        }
        return status == InventoryStatus.WARNING ? 1 : 0;
    }
}
