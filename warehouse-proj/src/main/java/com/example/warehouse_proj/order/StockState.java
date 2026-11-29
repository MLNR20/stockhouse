package com.example.warehouse_proj.order;

/** Where an order's goods stand as far as stock is concerned. */
public enum StockState {
    /** Nothing has been taken from stock. */
    NOT_TAKEN,
    /** The goods were taken out when the order shipped. */
    TAKEN,
    /** The goods came back and are on hold, waiting to be resent or released. */
    ON_HOLD,
    /** Shipped before stock was tracked: changing the order moves no stock. */
    UNTRACKED
}
