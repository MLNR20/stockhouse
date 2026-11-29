package com.example.warehouse_proj.stock;

public enum MovementType {
    /** A record was created by hand with this quantity. */
    OPENING,
    /** Someone corrected the quantity by hand. */
    ADJUSTMENT,
    /** Taken out for an order that was shipped. */
    ORDER_SHIPPED,
    /** Added back because a shipped order was cancelled. */
    ORDER_CANCELLED,
    /** Came back from the customer and was put on hold. */
    ORDER_RETURNED,
    /** Held goods sent out again. */
    ORDER_RESENT,
    /** Held goods made available again because the returned order was cancelled. */
    HOLD_RELEASED,
    /** A reorder arrived. */
    REORDER_RECEIVED
}
