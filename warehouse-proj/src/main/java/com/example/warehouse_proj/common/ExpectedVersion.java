package com.example.warehouse_proj.common;

import org.springframework.http.HttpStatus;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

/**
 * Stops one person's save from overwriting another's. A client that edits a record sends the version it read in the
 * If-Match header; if the record has changed since then, the save is refused (409). Two saves arriving at the same
 * moment are caught by the version column itself (see BaseEntity).
 */
public final class ExpectedVersion {

    public static final String HEADER = "If-Match";

    public static final String CHANGED_MESSAGE =
            "Someone else changed this record after you opened it. Close it and open it again to see the latest.";

    private ExpectedVersion() {
    }

    /** Call right after loading the record to be changed. Does nothing when the request names no version. */
    public static void require(BaseEntity record) {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            return;
        }
        String expected = attributes.getRequest().getHeader(HEADER);
        if (expected != null && !expected.replace("\"", "").trim().equals(Long.toString(record.getVersion()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, CHANGED_MESSAGE);
        }
    }
}
