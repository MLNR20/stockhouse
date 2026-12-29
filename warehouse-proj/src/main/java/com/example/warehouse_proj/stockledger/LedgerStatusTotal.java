package com.example.warehouse_proj.stockledger;

import com.example.warehouse_proj.order.OrderStatus;

import java.math.BigDecimal;

/** The ledger's entries with one status, added up. */
public record LedgerStatusTotal(OrderStatus status, long unitsShipped, BigDecimal amount) {
}
