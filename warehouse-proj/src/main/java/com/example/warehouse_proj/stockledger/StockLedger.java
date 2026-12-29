package com.example.warehouse_proj.stockledger;

import com.example.warehouse_proj.common.BaseEntity;
import com.example.warehouse_proj.order.OrderStatus;
import com.example.warehouse_proj.orderdetail.OrderDetail;
import com.example.warehouse_proj.product.Product;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One shipped order line: what was sold, what left the warehouse and what was left afterwards. The figures are those
 * of the moment it shipped; only the status changes later, following the order. When it shipped is
 * BaseEntity#createdAt.
 */
@Entity
@Table(name = "stock_ledger")
public class StockLedger extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    /** The line's total: its price times the units sold. */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    /** Counted in the unit the line was sold in, e.g. 2 (cases). */
    @Column(name = "units_sold", nullable = false)
    private int unitsSold;

    /** The name of that unit when it shipped; null for base units. */
    @Column(name = "sold_as", length = 100)
    private String soldAs;

    /** Counted in base units, e.g. 48. */
    @Column(name = "units_shipped", nullable = false)
    private int unitsShipped;

    /** The product's available stock, in base units, right after this line was taken. */
    @Column(name = "remaining_units", nullable = false)
    private int remainingUnits;

    protected StockLedger() {
    }

    /** For a line that has just been taken from stock. */
    public StockLedger(OrderDetail line, int unitsShipped, int remainingUnits) {
        this.product = line.getProduct();
        this.orderId = line.getCustomerOrder().getId();
        this.status = OrderStatus.SHIPPED;
        this.amount = line.getSalesPrice().multiply(BigDecimal.valueOf(line.getQuantity()));
        this.unitsSold = line.getQuantity();
        this.soldAs = line.getHowSold() == null ? null : line.getHowSold().getName();
        this.unitsShipped = unitsShipped;
        this.remainingUnits = remainingUnits;
    }

    public Product getProduct() {
        return product;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public void setStatus(OrderStatus status) {
        this.status = status;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public int getUnitsSold() {
        return unitsSold;
    }

    public String getSoldAs() {
        return soldAs;
    }

    public int getUnitsShipped() {
        return unitsShipped;
    }

    public int getRemainingUnits() {
        return remainingUnits;
    }
}
