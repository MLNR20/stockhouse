package com.example.warehouse_proj.reorder;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class ReorderDtos {

    private ReorderDtos() {
    }

    /**
     * expectedDate and howSoldId (the unit the quantity is counted in) are optional; status defaults to DRAFT on
     * create, unchanged on update.
     */
    public record Request(
            @NotNull UUID supplierId,
            @NotNull UUID productId,
            @NotNull @Min(1) @Max(1_000_000) Integer quantity,
            UUID howSoldId,
            LocalDate expectedDate,
            ReorderStatus status) {
    }

    /** A deleted unit is still named, with howSoldActive = false (true when there is no unit). */
    public record Response(
            UUID id,
            UUID supplierId,
            UUID productId,
            String productName,
            boolean productActive,
            int quantity,
            UUID howSoldId,
            String howSoldName,
            boolean howSoldActive,
            LocalDate expectedDate,
            ReorderStatus status,
            List<ReorderStatus> nextStatuses,
            boolean active,
            long version,
            Instant createdAt,
            Instant updatedAt) {

        static Response from(Reorder r) {
            return new Response(
                    r.getId(),
                    r.getSupplier().getId(),
                    r.getProduct().getId(),
                    r.getProduct().getName(),
                    r.getProduct().isActive(),
                    r.getQuantity(),
                    r.getHowSold() == null ? null : r.getHowSold().getId(),
                    r.getHowSold() == null ? null : r.getHowSold().getName(),
                    r.getHowSold() == null || r.getHowSold().isActive(),
                    r.getExpectedDate(),
                    r.getStatus(),
                    r.getStatus().next(),
                    r.isActive(),
                    r.getVersion(),
                    r.getCreatedAt(),
                    r.getUpdatedAt());
        }
    }
}
