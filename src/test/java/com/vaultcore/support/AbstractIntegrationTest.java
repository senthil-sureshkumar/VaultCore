package com.vaultcore.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Base class: starts a real PostgreSQL and Redis in Docker once per test run.
 * Real databases catch things H2 would hide (constraints, triggers, locking behaviour).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
// Most tests log in dozens of times from one address. RateLimitIntegrationTest turns limiting back on.
@TestPropertySource(properties = "vaultcore.rate-limit.enabled=false")
@Testcontainers
public abstract class AbstractIntegrationTest {

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static {
        // Started manually (singleton pattern) so all test classes share one container.
        POSTGRES.start();
        REDIS.start();
    }
}
