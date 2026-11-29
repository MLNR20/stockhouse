package com.example.warehouse_proj.inventory;

/** How a record's available stock compares with its minimum. Calculated, except for DISCONTINUED. */
public enum InventoryStatus {
    IN_STOCK,
    /** At or below the minimum, but more than half of it. */
    WARNING,
    /** Half the minimum or less, including nothing left. */
    DANGER,
    DISCONTINUED;

    public static InventoryStatus of(int available, int minimum) {
        if (available * 2L <= minimum) {
            return DANGER;
        }
        return available <= minimum ? WARNING : IN_STOCK;
    }
}
