package com.vaultcore.audit;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vaultcore.auth.dto.LoginRequest;
import com.vaultcore.auth.dto.RefreshRequest;
import com.vaultcore.auth.dto.TokenResponse;
import com.vaultcore.support.AbstractIntegrationTest;
import com.vaultcore.support.TestApi;
import com.vaultcore.support.TestApi.FundedAccount;
import com.vaultcore.support.TestApi.Session;
import com.vaultcore.transfer.dto.TransferResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

class AuditIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestApi api;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper mapper;

    private Session admin;

    @BeforeEach
    void setUp() {
        admin = api.createAdmin();
    }

    private List<Map<String, Object>> rows(String action, UUID actor) {
        return jdbc.queryForList("SELECT * FROM audit_log WHERE action = ? AND actor_user_id = ? ORDER BY id",
                action, actor);
    }

    private int count(String action, UUID actor) {
        return rows(action, actor).size();
    }

    private ResponseEntity<TokenResponse> login(String email, String password) {
        return api.call(HttpMethod.POST, "/api/auth/login", null, new LoginRequest(email, password),
                TokenResponse.class);
    }

    @Test
    void registrationIsAuditedWithoutThePassword() {
        Session alice = api.registerCustomer();

        List<Map<String, Object>> rows = rows(AuditActions.REGISTER, alice.userId());

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("details").toString()).contains(alice.email())
                .doesNotContain(TestApi.PASSWORD).doesNotContain("password");
        assertThat(rows.get(0).get("ip_address")).isNotNull();
    }

    @Test
    void successfulLoginIsAudited() {
        Session alice = api.registerCustomer();   // registerCustomer logs in once

        assertThat(count(AuditActions.LOGIN_SUCCESS, alice.userId())).isEqualTo(1);
        login(alice.email(), TestApi.PASSWORD);
        assertThat(count(AuditActions.LOGIN_SUCCESS, alice.userId())).isEqualTo(2);
    }

    @Test
    void failedLoginForKnownUserIsAuditedEvenThoughTheRequestFails() {
        Session alice = api.registerCustomer();

        ResponseEntity<TokenResponse> response = login(alice.email(), "wrong-password");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        List<Map<String, Object>> rows = rows(AuditActions.LOGIN_FAILURE, alice.userId());
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("details").toString()).contains("bad_password").doesNotContain("wrong-password");
    }

    @Test
    void failedLoginForUnknownEmailIsAuditedWithNoActor() {
        String email = "nobody-" + UUID.randomUUID() + "@test.com";

        login(email, "whatever-pass");

        Integer rows = jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = ? AND actor_user_id IS NULL "
                + "AND details ->> 'email' = ? AND details ->> 'reason' = 'unknown_email'",
                Integer.class, AuditActions.LOGIN_FAILURE, email);
        assertThat(rows).isEqualTo(1);
    }

    @Test
    void refreshTokenReuseIsAudited() {
        Session alice = api.registerCustomer();
        TokenResponse tokens = login(alice.email(), TestApi.PASSWORD).getBody();
        api.call(HttpMethod.POST, "/api/auth/refresh", null, new RefreshRequest(tokens.refreshToken()),
                TokenResponse.class);

        api.call(HttpMethod.POST, "/api/auth/refresh", null, new RefreshRequest(tokens.refreshToken()), String.class);

        assertThat(count(AuditActions.TOKEN_REUSE_DETECTED, alice.userId())).isEqualTo(1);
    }

    @Test
    void logoutIsAudited() {
        Session alice = api.registerCustomer();
        TokenResponse tokens = login(alice.email(), TestApi.PASSWORD).getBody();

        api.call(HttpMethod.POST, "/api/auth/logout", null, new RefreshRequest(tokens.refreshToken()), Void.class);

        assertThat(count(AuditActions.LOGOUT, alice.userId())).isEqualTo(1);
    }

    @Test
    void accountCreationAndDepositAreAudited() {
        Session alice = api.registerCustomer();
        var account = api.openAccount(alice, "USD");
        api.deposit(admin, account.id(), 4_200);

        assertThat(count(AuditActions.ACCOUNT_CREATED, alice.userId())).isEqualTo(1);
        List<Map<String, Object>> deposits = rows(AuditActions.DEPOSIT, admin.userId());
        assertThat(deposits).anySatisfy(r -> assertThat(r.get("details").toString())
                .contains(account.id().toString()).contains("4200"));
    }

    @Test
    void completedTransferIsAuditedOnceAndReplayAddsNothing() {
        FundedAccount alice = api.fundedAccount(admin, "INR", 10_000);
        FundedAccount bob = api.fundedAccount(admin, "INR", 0);
        String key = "audit-" + UUID.randomUUID();
        TransferResponse transfer = api.parseTransfer(api.transfer(alice.owner(), key, alice.id(), bob.id(), 1_500));

        api.transfer(alice.owner(), key, alice.id(), bob.id(), 1_500);   // replay

        List<Map<String, Object>> rows = rows(AuditActions.TRANSFER_COMPLETED, alice.owner().userId());
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("entity_id")).isEqualTo(transfer.id().toString());
        assertThat(rows.get(0).get("details").toString()).contains("1500");
    }

    @Test
    void rejectedTransferLeavesNoTransferAuditRow() {
        FundedAccount alice = api.fundedAccount(admin, "INR", 100);
        FundedAccount bob = api.fundedAccount(admin, "INR", 0);

        ResponseEntity<String> response = api.transfer(alice.owner(), "k-" + UUID.randomUUID(), alice.id(),
                bob.id(), 5_000);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(count(AuditActions.TRANSFER_COMPLETED, alice.owner().userId())).isZero();
    }

    // ---------- admin read endpoint ----------

    @Test
    void customersCannotReadTheAuditLog() {
        Session alice = api.registerCustomer();

        assertThat(api.call(HttpMethod.GET, "/api/admin/audit-log", alice.accessToken(), null, String.class)
                .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void adminCanFilterAndPageTheAuditLog() throws Exception {
        FundedAccount alice = api.fundedAccount(admin, "INR", 5_000);
        FundedAccount bob = api.fundedAccount(admin, "INR", 0);
        api.transfer(alice.owner(), "k-" + UUID.randomUUID(), alice.id(), bob.id(), 100);

        ResponseEntity<String> response = api.call(HttpMethod.GET,
                "/api/admin/audit-log?action=TRANSFER_COMPLETED&page=0&size=5", admin.accessToken(), null,
                String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode body = mapper.readTree(response.getBody());
        assertThat(body.get("size").asInt()).isEqualTo(5);
        assertThat(body.get("totalElements").asInt()).isGreaterThanOrEqualTo(1);
        body.get("content").forEach(n -> assertThat(n.get("action").asText()).isEqualTo("TRANSFER_COMPLETED"));
        assertThat(body.get("content").get(0).get("details").get("amountMinor").asInt()).isEqualTo(100);
    }

    @Test
    void auditLogPagingIsValidated() {
        assertThat(api.call(HttpMethod.GET, "/api/admin/audit-log?size=0", admin.accessToken(), null, String.class)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
