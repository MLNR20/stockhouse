package com.example.warehouse_proj.howsold;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class HowSoldDtos {

    private HowSoldDtos() {
    }

    /** level: 1 is the highest unit (e.g. Pallet), 5 the lowest (e.g. Each). */
    public record Request(
            @NotBlank @Size(max = 100) String name,
            @NotNull @Min(HowSold.HIGHEST_LEVEL) @Max(HowSold.LOWEST_LEVEL) Integer level) {
    }

    public record Response(
            UUID id,
            String name,
            int level,
            boolean active,
            long version,
            Instant createdAt,
            Instant updatedAt) {

        static Response from(HowSold h) {
            return new Response(
                    h.getId(), h.getName(), h.getLevel(), h.isActive(), h.getVersion(), h.getCreatedAt(), h.getUpdatedAt());
        }
    }
}
