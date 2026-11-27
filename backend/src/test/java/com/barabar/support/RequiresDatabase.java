package com.barabar.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.testcontainers.DockerClientFactory;

/**
 * Runs the test only when a MySQL is available: either an external one named by the
 * TEST_DB_URL environment variable, or Docker for Testcontainers. Otherwise the test is
 * reported as skipped, never as passed.
 *
 * On a CI machine (the CI environment variable is "true", as GitHub Actions sets it) there is
 * no excuse for a missing database, so there the tests fail instead: a green build must
 * never mean "most of the tests did not run".
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@ExtendWith(RequiresDatabase.Condition.class)
public @interface RequiresDatabase {

    class Condition implements ExecutionCondition {

        @Override
        public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
            if (TestDatabase.externalUrl() != null) {
                return ConditionEvaluationResult.enabled("Using the MySQL at TEST_DB_URL");
            }
            if (dockerAvailable()) {
                return ConditionEvaluationResult.enabled("Using a Testcontainers MySQL");
            }
            if ("true".equalsIgnoreCase(System.getenv("CI"))) {
                throw new IllegalStateException(
                        "CI has no database for the integration tests: Docker is not available and TEST_DB_URL is not set.");
            }
            return ConditionEvaluationResult.disabled(
                    "No database: set TEST_DB_URL (with TEST_DB_USER and TEST_DB_PASSWORD) or start Docker");
        }

        private static boolean dockerAvailable() {
            try {
                return DockerClientFactory.instance().isDockerAvailable();
            } catch (Throwable e) {
                return false;
            }
        }
    }
}
