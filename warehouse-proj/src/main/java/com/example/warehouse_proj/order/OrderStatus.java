package com.example.warehouse_proj.order;

import java.util.EnumSet;
import java.util.Set;

public enum OrderStatus {
    PENDING,
    CONFIRMED,
    SHIPPED,
    DELIVERED,
    /** Came back from the customer; the goods are on hold until the order is resent or cancelled. */
    RETURNED,
    /** Final. */
    CANCELLED;

    /** The statuses an order may change to from this one. */
    public Set<OrderStatus> next() {
        return switch (this) {
            case PENDING -> EnumSet.of(CONFIRMED, CANCELLED);
            case CONFIRMED -> EnumSet.of(PENDING, SHIPPED, CANCELLED);
            case SHIPPED -> EnumSet.of(DELIVERED, RETURNED, CANCELLED);
            case DELIVERED -> EnumSet.of(RETURNED);
            case RETURNED -> EnumSet.of(SHIPPED, CANCELLED);
            case CANCELLED -> EnumSet.noneOf(OrderStatus.class);
        };
    }
}
