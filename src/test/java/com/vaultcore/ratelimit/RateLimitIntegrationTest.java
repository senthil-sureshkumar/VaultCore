package com.vaultcore.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import com.vaultcore.audit.AuditActions;
import com.vaultcore.auth.dto.LoginRequest;
import com.vaultcore.support.AbstractIntegrationTest;
import com.vaultcore.support.TestApi;
import com.vaultcore.support.TestApi.FundedAccount;
import com.vaultcore.support.TestApi.Session;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

/** Limiting switched ON with tiny limits. Test setup logs in first, THEN clears the counters. */
@TestPropertySource(properties = {
        "vaultcore.rate-limit.enabled=true",
        "vaultcore.rate-limit.window=30s",
        "vaultcore.rate-limit.login-per-ip=5",
        "vaultcore.rate-limit.login-per-email=3",
        "vaultcore.rate-limit.transfer-per-user=3",
        "vaultcore.rate-limit.lookup-per-user=3"})
class RateLimitIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestApi api;
    @Autowired
    private StringRedisTemplate redis;
    @Autowired
    private JdbcTemplate jdbc;

    private Session admin;

    @BeforeEach
    void setUp() {
        admin = api.createAdmin();
        clearCounters();
    }

    private void clearCounters() {
        Set<String> keys = redis.keys("rl:*");
        if (keys != null && !keys.isEmpty()) {
            redis.delete(keys);
        }
    }

    private ResponseEntity<String> login(String email, String password) {
        return api.call(HttpMethod.POST, "/api/auth/login", null, new LoginRequest(email, password), String.class);
    }

    private static String unknownEmail() {
        return "ghost-" + UUID.randomUUID() + "@test.com";
    }

    @Test
    void loginIsLimitedPerIpAddressWithRetryAfter() {
        for (int i = 0; i < 5; i++) {
            assertThat(login(unknownEmail(), "pw-123456").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }

        ResponseEntity<String> sixth = login(unknownEmail(), "pw-123456");

        assertThat(sixth.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(Long.parseLong(sixth.getHeaders().getFirst("Retry-After"))).isBetween(1L, 30L);
        assertThat(sixth.getBody()).contains("\"status\":429").doesNotContain("Exception");
    }

    @Test
    void rateLimitedLoginsAreAuditedOncePerWindowNotPerRequest() {
        for (int i = 0; i < 9; i++) {   // 5 allowed, 4 rejected
            login(unknownEmail(), "pw-123456");
        }

        Integer audited = jdbc.queryForObject(
                "SELECT count(*) FROM audit_log WHERE action = ? AND entity_id = '/api/auth/login' "
                        + "AND id > (SELECT COALESCE(MAX(id), 0) - 50 FROM audit_log)",
                Integer.class, AuditActions.RATE_LIMITED);
        assertThat(audited).isEqualTo(1);
    }

    @Test
    void loginIsLimitedPerEmailEvenWithTheCorrectPassword() {
        Session alice = api.registerCustomer();
        clearCounters();

        for (int i = 0; i < 3; i++) {
            assertThat(login(alice.email(), "wrong-password").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }
        ResponseEntity<String> fourth = login(alice.email(), TestApi.PASSWORD);

        assertThat(fourth.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(fourth.getHeaders().getFirst("Retry-After")).isNotNull();
    }

    @Test
    void transfersAreLimitedPerUserNotGlobally() {
        FundedAccount alice = api.fundedAccount(admin, "INR", 100_000);
        FundedAccount carol = api.fundedAccount(admin, "INR", 100_000);
        FundedAccount bob = api.fundedAccount(admin, "INR", 0);
        clearCounters();

        for (int i = 0; i < 3; i++) {
            assertThat(api.transfer(alice.owner(), "a-" + UUID.randomUUID(), alice.id(), bob.id(), 100)
                    .getStatusCode()).isEqualTo(HttpStatus.CREATED);
        }
        ResponseEntity<String> blocked = api.transfer(alice.owner(), "a-" + UUID.randomUUID(), alice.id(),
                bob.id(), 100);
        ResponseEntity<String> otherUser = api.transfer(carol.owner(), "c-" + UUID.randomUUID(), carol.id(),
                bob.id(), 100);

        assertThat(blocked.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(otherUser.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(api.balanceOf(alice.owner(), alice.id())).isEqualTo(99_700);   // the blocked one moved nothing
    }

    @Test
    void accountLookupIsLimitedPerUserSoNumbersCannotBeEnumerated() {
        Session alice = api.registerCustomer();
        Session bob = api.registerCustomer();
        clearCounters();
        String path = "/api/accounts/lookup?accountNumber=VC000000000000";

        for (int i = 0; i < 3; i++) {
            assertThat(api.call(HttpMethod.GET, path, alice.accessToken(), null, String.class).getStatusCode())
                    .isEqualTo(HttpStatus.NOT_FOUND);
        }

        assertThat(api.call(HttpMethod.GET, path, alice.accessToken(), null, String.class).getStatusCode())
                .isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(api.call(HttpMethod.GET, path, bob.accessToken(), null, String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void unauthenticatedTransferIs401NotRateLimited() {
        for (int i = 0; i < 6; i++) {
            assertThat(api.transfer(null, "k-" + UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 100)
                    .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }
    }

    @Test
    void otherEndpointsAreNotLimited() {
        Session alice = api.registerCustomer();
        clearCounters();

        for (int i = 0; i < 10; i++) {
            assertThat(api.call(HttpMethod.GET, "/api/accounts", alice.accessToken(), null, String.class)
                    .getStatusCode()).isEqualTo(HttpStatus.OK);
        }
    }

    @Test
    void counterExpiresAfterTheWindowAndLoginWorksAgain() throws Exception {
        Session alice = api.registerCustomer();
        clearCounters();
        for (int i = 0; i < 3; i++) {
            login(alice.email(), "wrong-password");
        }
        assertThat(login(alice.email(), TestApi.PASSWORD).getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

        // Fast-forward: shorten the remaining life of every counter instead of sleeping 30 seconds.
        for (String key : redis.keys("rl:*")) {
            redis.expire(key, Duration.ofSeconds(1));
        }
        Thread.sleep(1_300);

        assertThat(login(alice.email(), TestApi.PASSWORD).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void everyCounterHasAnExpiryOtherwiseRedisWouldFillUp() {
        login(unknownEmail(), "pw-123456");

        Set<String> keys = redis.keys("rl:*");

        assertThat(keys).isNotEmpty();
        for (String key : keys) {
            assertThat(redis.getExpire(key)).as(key).isPositive();
        }
    }
}
