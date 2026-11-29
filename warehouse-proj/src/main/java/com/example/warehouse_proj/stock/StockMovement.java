package com.example.warehouse_proj.stock;

import com.example.warehouse_proj.common.BaseEntity;
import com.example.warehouse_proj.inventory.Inventory;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.UUID;

/** One change to a record's stock, never edited afterwards. When it happened is BaseEntity#createdAt. */
@Entity
@Table(name = "stock_movements")
public class StockMovement extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "inventory_id", nullable = false)
    private Inventory inventory;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MovementType type;

    @Column(name = "available_change", nullable = false)
    private int availableChange;

    @Column(name = "held_change", nullable = false)
    private int heldChange;

    @Column(name = "available_after", nullable = false)
    private int availableAfter;

    @Column(name = "held_after", nullable = false)
    private int heldAfter;

    @Column(name = "order_id")
    private UUID orderId;

    @Column(name = "reorder_id")
    private UUID reorderId;

    @Column(name = "performed_by", nullable = false, length = 256)
    private String performedBy;

    protected StockMovement() {
    }

    /** Call after the record's quantities have been changed: they are stored as the "after" values. */
    StockMovement(Inventory inventory, MovementType type, int availableChange, int heldChange, StockSource source,
            String performedBy) {
        this.inventory = inventory;
        this.type = type;
        this.availableChange = availableChange;
        this.heldChange = heldChange;
        this.availableAfter = inventory.getBaseQuantity();
        this.heldAfter = inventory.getHeldQuantity();
        this.orderId = source.orderId();
        this.reorderId = source.reorderId();
        this.performedBy = performedBy;
    }

    public MovementType getType() {
        return type;
    }

    public int getAvailableChange() {
        return availableChange;
    }

    public int getHeldChange() {
        return heldChange;
    }

    public int getAvailableAfter() {
        return availableAfter;
    }

    public int getHeldAfter() {
        return heldAfter;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public UUID getReorderId() {
        return reorderId;
    }

    public String getPerformedBy() {
        return performedBy;
    }
}
