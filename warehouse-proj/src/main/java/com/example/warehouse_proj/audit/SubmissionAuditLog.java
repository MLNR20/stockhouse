package com.example.warehouse_proj.audit;

import com.example.warehouse_proj.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;

/** Append-only record of one submission: who sent it, what they sent and when. */
@Entity
@Table(name = "submission_audit_logs")
public class SubmissionAuditLog extends BaseEntity {

    @Column(name = "submitted_by", nullable = false, columnDefinition = "text")
    private String submittedBy;

    /** The submitted data as JSON, with passwords redacted. */
    @Column(nullable = false, columnDefinition = "text")
    private String payload;

    /** The date and time of the submission. */
    @Column(name = "submitted_at", nullable = false)
    private Instant submittedAt;

    /** The time of day of the submission, in the server's time zone. */
    @Column(name = "submitted_time", nullable = false)
    private LocalTime submittedTime;

    protected SubmissionAuditLog() {
    }

    public SubmissionAuditLog(String submittedBy, String payload, ZonedDateTime submitted) {
        this.submittedBy = submittedBy;
        this.payload = payload;
        this.submittedAt = submitted.toInstant();
        this.submittedTime = submitted.toLocalTime().truncatedTo(ChronoUnit.SECONDS);
    }

    public String getSubmittedBy() {
        return submittedBy;
    }

    public String getPayload() {
        return payload;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public LocalTime getSubmittedTime() {
        return submittedTime;
    }
}
