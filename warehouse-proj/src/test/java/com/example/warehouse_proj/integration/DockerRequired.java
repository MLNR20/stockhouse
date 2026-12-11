package com.example.warehouse_proj.integration;

import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.testcontainers.DockerClientFactory;

/**
 * Skips the tests on a machine without Docker, but not in CI, where a missing Docker must fail the build rather
 * than pass it quietly. An extension rather than {@code @EnabledIf}, because subclasses inherit extensions.
 */
class DockerRequired implements ExecutionCondition {

    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
        if (System.getenv("CI") != null) {
            return ConditionEvaluationResult.enabled("CI must have Docker");
        }
        try {
            return DockerClientFactory.instance().isDockerAvailable()
                    ? ConditionEvaluationResult.enabled("Docker is running")
                    : ConditionEvaluationResult.disabled("Docker is not running");
        } catch (RuntimeException e) {
            // Looking for Docker can itself fail, for example on a PATH entry containing a quote.
            return ConditionEvaluationResult.disabled("Could not look for Docker: " + e.getMessage());
        }
    }
}
