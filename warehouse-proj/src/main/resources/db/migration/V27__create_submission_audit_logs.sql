-- What was submitted, by whom and when. Secrets are redacted before a payload is stored.
CREATE TABLE submission_audit_logs (
    id              UUID         PRIMARY KEY,
    submitted_by    TEXT         NOT NULL,
    payload         TEXT         NOT NULL,
    submitted_at    TIMESTAMPTZ  NOT NULL,
    submitted_time  TIME         NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ,
    version         BIGINT       NOT NULL DEFAULT 0,
    is_active       BOOLEAN      NOT NULL DEFAULT TRUE
);

CREATE INDEX idx_submission_audit_logs_submitted_at ON submission_audit_logs (submitted_at DESC);
