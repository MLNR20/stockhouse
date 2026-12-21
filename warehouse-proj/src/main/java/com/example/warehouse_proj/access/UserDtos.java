package com.example.warehouse_proj.access;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** What the user admin endpoints (/users) take and return. */
public final class UserDtos {

    private UserDtos() {
    }

    public record Request(
            @NotBlank @Size(max = 100) String firstName,
            @NotBlank @Size(max = 100) String lastName,
            @NotBlank @Email @Size(max = 256) String email,
            /** Required when adding a user; leave empty when editing to keep the current password. */
            @Size(min = 8, max = 72) String password,
            @NotNull UUID roleId,
            /** Whether the user may sign in. Left out: a new user is approved, an edited one keeps its state. */
            Boolean approved) {
    }

    /** Approve (true) or withdraw approval from (false) one user. */
    public record ApprovalRequest(@NotNull Boolean approved) {
    }

    public record Response(
            UUID id,
            String firstName,
            String lastName,
            String email,
            UUID roleId,
            String roleName,
            boolean approved,
            long version,
            Instant createdAt,
            Instant updatedAt) {
    }
}
