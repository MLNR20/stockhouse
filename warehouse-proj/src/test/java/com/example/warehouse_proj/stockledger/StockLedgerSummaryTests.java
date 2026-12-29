package com.example.warehouse_proj.stockledger;

import com.example.warehouse_proj.inventory.StockTotals;
import com.example.warehouse_proj.order.OrderStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StockLedgerSummaryTests {

    private static LedgerStatusTotal total(OrderStatus status, long units, int amount) {
        return new LedgerStatusTotal(status, units, BigDecimal.valueOf(amount));
    }

    @Test
    void goodsThatCameBackAreShippedButNotSold() {
        StockLedgerDtos.Summary summary = StockLedgerDtos.Summary.of(
                List.of(total(OrderStatus.SHIPPED, 5, 50), total(OrderStatus.DELIVERED, 3, 30),
                        total(OrderStatus.RETURNED, 2, 20), total(OrderStatus.CANCELLED, 1, 10)),
                new StockTotals(40, 2));

        assertEquals(8, summary.unitsSold());
        assertEquals(BigDecimal.valueOf(80), summary.salesAmount());
        assertEquals(11, summary.unitsShipped());
        assertEquals(3, summary.unitsCameBack());
        assertEquals(40, summary.remainingUnits());
        assertEquals(2, summary.heldUnits());
    }

    @Test
    void anEmptyLedgerAddsUpToNothing() {
        StockLedgerDtos.Summary summary = StockLedgerDtos.Summary.of(List.of(), new StockTotals(7, 0));

        assertEquals(0, summary.unitsShipped());
        assertEquals(BigDecimal.ZERO, summary.salesAmount());
        assertEquals(7, summary.remainingUnits());
    }
}
