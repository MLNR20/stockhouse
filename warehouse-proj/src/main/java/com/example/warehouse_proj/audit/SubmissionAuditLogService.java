package com.example.warehouse_proj.audit;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.ZonedDateTime;

@Service
public class SubmissionAuditLogService {

    static final String REDACTED = "[redacted]";

    private final SubmissionAuditLogRepository logs;
    private final JsonMapper json;

    public SubmissionAuditLogService(SubmissionAuditLogRepository logs, JsonMapper json) {
        this.logs = logs;
        this.json = json;
    }

    /**
     * Records a submission in its own transaction, so it is kept even when the request it
     * describes fails. Any "password" field in the payload is redacted before it is stored.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String submittedBy, Object payload) {
        JsonNode body = json.valueToTree(payload);
        for (JsonNode holder : body.findParents("password")) {
            ((ObjectNode) holder).put("password", REDACTED);
        }
        logs.save(new SubmissionAuditLog(submittedBy, json.writeValueAsString(body), ZonedDateTime.now()));
    }
}
