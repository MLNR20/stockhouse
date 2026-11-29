package com.example.warehouse_proj.audit;

import com.example.warehouse_proj.auth.AuthDtos.LoginRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class SubmissionAuditLogServiceTests {

    private final SubmissionAuditLogRepository logs = mock(SubmissionAuditLogRepository.class);
    private final JsonMapper json = JsonMapper.builder().build();
    private final SubmissionAuditLogService service = new SubmissionAuditLogService(logs, json);

    private SubmissionAuditLog recorded() {
        service.record("a@example.com", new LoginRequest("A@example.com", "secret-password"));
        ArgumentCaptor<SubmissionAuditLog> saved = ArgumentCaptor.forClass(SubmissionAuditLog.class);
        verify(logs).save(saved.capture());
        return saved.getValue();
    }

    @Test
    void savesWhoSubmittedAndWhatTheySent() {
        SubmissionAuditLog log = recorded();

        assertEquals("a@example.com", log.getSubmittedBy());
        assertEquals("A@example.com", json.readTree(log.getPayload()).get("email").asString());
    }

    @Test
    void thePasswordIsNeverStored() {
        SubmissionAuditLog log = recorded();

        assertFalse(log.getPayload().contains("secret-password"));
        assertEquals(SubmissionAuditLogService.REDACTED,
                json.readTree(log.getPayload()).get("password").asString());
    }

    @Test
    void savesWhenItWasSubmitted() {
        Instant before = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        SubmissionAuditLog log = recorded();

        assertFalse(log.getSubmittedAt().isBefore(before));
        assertFalse(log.getSubmittedAt().isAfter(Instant.now()));
        assertEquals(0, log.getSubmittedTime().getNano());
    }
}
