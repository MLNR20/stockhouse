package com.example.warehouse_proj.stockledger;

import com.example.warehouse_proj.inventory.StockTotals;
import com.example.warehouse_proj.order.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class StockLedgerDtos {

    private StockLedgerDtos() {
    }

    /**
     * How goods have moved, in base units. Everything shipped is either still sold (shipped or delivered) or has come
     * back (returned or cancelled), so unitsShipped = unitsSold + unitsCameBack.
     *
     * @param salesAmount    the value of what is still sold
     * @param remainingUnits available stock of all products now
     * @param heldUnits      returned goods waiting to be resent or released
     */
    public record Summary(
            long unitsSold,
            BigDecimal salesAmount,
            long unitsShipped,
            long unitsCameBack,
            long remainingUnits,
            long heldUnits) {

        static Summary of(List<LedgerStatusTotal> totals, StockTotals stock) {
            long sold = 0;
            long cameBack = 0;
            BigDecimal amount = BigDecimal.ZERO;
            for (LedgerStatusTotal total : totals) {
                if (total.status() == OrderStatus.SHIPPED || total.status() == OrderStatus.DELIVERED) {
                    sold += total.unitsShipped();
                    amount = amount.add(total.amount());
                } else {
                    cameBack += total.unitsShipped();
                }
            }
            return new Summary(sold, amount, sold + cameBack, cameBack, stock.available(), stock.held());
        }
    }

    public record Response(
            UUID id,
            UUID orderId,
            String productName,
            boolean productActive,
            OrderStatus status,
            BigDecimal amount,
            int unitsSold,
            String soldAs,
            int unitsShipped,
            int remainingUnits,
            Instant createdAt) {

        public static Response from(StockLedger row) {
            return new Response(
                    row.getId(),
                    row.getOrderId(),
                    row.getProduct().getName(),
                    row.getProduct().isActive(),
                    row.getStatus(),
                    row.getAmount(),
                    row.getUnitsSold(),
                    row.getSoldAs(),
                    row.getUnitsShipped(),
                    row.getRemainingUnits(),
                    row.getCreatedAt());
        }
    }
}
