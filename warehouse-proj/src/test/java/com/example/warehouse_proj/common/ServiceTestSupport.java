package com.example.warehouse_proj.common;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.function.Executable;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Small things that service and request tests share. */
public final class ServiceTestSupport {

    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    private ServiceTestSupport() {
    }

    /** The action must be refused with this status; the exception is returned so its reason can be checked. */
    public static ResponseStatusException assertRefused(HttpStatus status, Executable action) {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, action);
        assertEquals(status, e.getStatusCode(), e.getReason());
        return e;
    }

    /** Names of the fields that bean validation rejects. */
    public static Set<String> invalidFields(Object request) {
        return VALIDATOR.validate(request).stream()
                .map(violation -> violation.getPropertyPath().toString())
                .collect(Collectors.toSet());
    }

    /**
     * Puts a request on this thread whose If-Match header names {@code version} (null: no header).
     * Follow with {@link #clearRequest()} after the test.
     */
    public static void requestNamingVersion(String version) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (version != null) {
            request.addHeader(ExpectedVersion.HEADER, version);
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    public static void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    /** Stands in for Hibernate, which raises the version each time a record changes. */
    public static void setVersion(BaseEntity record, long version) {
        ReflectionTestUtils.setField(record, "version", version);
    }
}
