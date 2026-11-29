package com.example.warehouse_proj.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiRateLimiterTests {

    /** A clock the test moves forward by hand. */
    private static final class TestClock extends Clock {

        private Instant now = Instant.parse("2026-01-01T00:00:00Z");

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    private final TestClock clock = new TestClock();

    @Test
    void refusesRequestsOverTheLimitUntilTheMinuteEnds() {
        ApiRateLimiter limiter = new ApiRateLimiter(3, 2, clock);
        for (int i = 0; i < 3; i++) {
            assertEquals(0, limiter.secondsToWait("ann", "1.1.1.1"));
        }
        clock.advance(Duration.ofSeconds(20));
        assertEquals(40, limiter.secondsToWait("ann", "1.1.1.1"));

        clock.advance(Duration.ofSeconds(40));
        assertEquals(0, limiter.secondsToWait("ann", "1.1.1.1"));
    }

    @Test
    void countsPeopleByAccountAndSignedOutCallersByAddress() {
        ApiRateLimiter limiter = new ApiRateLimiter(1, 1, clock);

        assertEquals(0, limiter.secondsToWait("ann", "1.1.1.1"));
        assertEquals(0, limiter.secondsToWait("ben", "1.1.1.1"), "another account at the same address");
        assertEquals(0, limiter.secondsToWait(null, "1.1.1.1"), "signed out is counted separately");
        assertTrue(limiter.secondsToWait("ann", "2.2.2.2") > 0, "moving address does not reset an account");
        assertTrue(limiter.secondsToWait(null, "1.1.1.1") > 0);
        assertEquals(0, limiter.secondsToWait(null, "2.2.2.2"));
    }

    @Test
    void zeroSwitchesALimitOff() {
        ApiRateLimiter limiter = new ApiRateLimiter(0, 0, clock);
        for (int i = 0; i < 1000; i++) {
            assertEquals(0, limiter.secondsToWait(null, "1.1.1.1"));
        }
    }

    @Test
    void theFilterAnswers429WithRetryAfterAndLeavesOtherPathsAlone() throws Exception {
        ApiRateLimitFilter filter = new ApiRateLimitFilter(new ApiRateLimiter(1, 1, clock));

        MockFilterChain first = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/orders"), new MockHttpServletResponse(), first);
        assertNotNull(first.getRequest(), "the first request goes through");

        MockHttpServletResponse refused = new MockHttpServletResponse();
        MockFilterChain second = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/orders"), refused, second);
        assertNull(second.getRequest());
        assertEquals(429, refused.getStatus());
        assertEquals("60", refused.getHeader("Retry-After"));
        assertTrue(refused.getContentAsString().contains("Try again in 60 seconds."));

        MockFilterChain webSocket = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("GET", "/ws"), new MockHttpServletResponse(), webSocket);
        assertNotNull(webSocket.getRequest());
    }
}
