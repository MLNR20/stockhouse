package com.example.warehouse_proj.integration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Starting at all proves a lot: every migration ran on an empty database and Hibernate accepted the result. */
class StartupIntegrationTests extends IntegrationTest {

    @Autowired
    Flyway flyway;

    @Test
    void everyMigrationIsApplied() {
        assertTrue(flyway.info().applied().length > 0);
        assertEquals(0, flyway.info().pending().length);
    }

    @Test
    void theFirstAdminCanSignInAndHoldsTheAdminRole() throws Exception {
        String me = read(signInAsAdmin(), "/api/v1/auth/me");

        assertTrue(me.contains("\"role\":\"admin\""), me);
    }
}
