package com.example.warehouse_proj.inventory;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

public final class InventoryDtos {

    private InventoryDtos() {
    }

    /**
     * baseQuantity and minimumThreshold are optional: 0 on create, unchanged on update when left out. howSoldId is
     * optional too; null means "not set" (on update it clears the unit). The level (status) is calculated, so it is
     * not sent; discontinued marks a product that is no longer stocked (unchanged on update when left out).
     */
    public record Request(
            @NotNull UUID productId,
            @Min(0) @Max(1_000_000) Integer baseQuantity,
            @Min(0) @Max(1_000_000) Integer minimumThreshold,
            UUID howSoldId,
            Boolean discontinued) {
    }

    /**
     * belowMinimum is true when the quantity on hand is at or below the minimum threshold. A deleted product or
     * unit is still named, with productActive / howSoldActive = false (howSoldActive is true when there is no unit).
     */
    public record Response(
            UUID id,
            UUID productId,
            String productName,
            boolean productActive,
            InventoryStatus status,
            int baseQuantity,
            int heldQuantity,
            int minimumThreshold,
            boolean belowMinimum,
            UUID howSoldId,
            String howSoldName,
            boolean howSoldActive,
            boolean active,
            long version,
            Instant createdAt,
            Instant updatedAt) {

        static Response from(Inventory i) {
            return new Response(
                    i.getId(),
                    i.getProduct().getId(),
                    i.getProduct().getName(),
                    i.getProduct().isActive(),
                    i.getStatus(),
                    i.getBaseQuantity(),
                    i.getHeldQuantity(),
                    i.getMinimumThreshold(),
                    i.getBaseQuantity() <= i.getMinimumThreshold(),
                    i.getHowSold() == null ? null : i.getHowSold().getId(),
                    i.getHowSold() == null ? null : i.getHowSold().getName(),
                    i.getHowSold() == null || i.getHowSold().isActive(),
                    i.isActive(),
                    i.getVersion(),
                    i.getCreatedAt(),
                    i.getUpdatedAt());
        }
    }
}
