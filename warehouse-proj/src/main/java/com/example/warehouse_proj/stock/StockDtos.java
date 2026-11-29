package com.example.warehouse_proj.stock;

import java.time.Instant;
import java.util.UUID;

public final class StockDtos {

    private StockDtos() {
    }

    /** One line of a record's stock history. */
    public record Movement(
            UUID id,
            MovementType type,
            int availableChange,
            int heldChange,
            int availableAfter,
            int heldAfter,
            UUID orderId,
            UUID reorderId,
            String performedByName,
            Instant createdAt) {

        static Movement from(StockMovement m, String performedByName) {
            return new Movement(m.getId(), m.getType(), m.getAvailableChange(), m.getHeldChange(),
                    m.getAvailableAfter(), m.getHeldAfter(), m.getOrderId(), m.getReorderId(), performedByName,
                    m.getCreatedAt());
        }
    }
}
