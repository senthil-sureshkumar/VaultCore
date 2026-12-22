package com.vaultcore.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vaultcore.account.dto.AccountResponse;
import com.vaultcore.transfer.dto.TransferRequest;
import com.vaultcore.transfer.dto.TransferResponse;
import com.vaultcore.account.dto.CreateAccountRequest;
import com.vaultcore.auth.dto.LoginRequest;
import com.vaultcore.auth.dto.RegisterRequest;
import com.vaultcore.auth.dto.TokenResponse;
import com.vaultcore.auth.dto.UserResponse;
import com.vaultcore.ledger.DepositRequest;
import com.vaultcore.ledger.DepositResponse;
import com.vaultcore.user.Role;
import com.vaultcore.user.User;
import com.vaultcore.user.UserRepository;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Test-only helper (lives in src/test) so tests read like a story:
 * "register a customer, open an account, admin deposits money".
 */
@Component
public class TestApi {

    public static final String PASSWORD = "S3cure-pass!";

    /** A logged-in test user. */
    public record Session(UUID userId, String email, String accessToken) {
    }

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private ObjectMapper objectMapper;

    public <T> ResponseEntity<T> call(HttpMethod method, String path, String accessToken, Object body,
                                      Class<T> responseType) {
        HttpHeaders headers = new HttpHeaders();
        if (accessToken != null) {
            headers.setBearerAuth(accessToken);
        }
        return rest.exchange(path, method, new HttpEntity<>(body, headers), responseType);
    }

    public Session registerCustomer() {
        String email = "user-" + UUID.randomUUID() + "@test.com";
        UserResponse user = rest.postForEntity("/api/auth/register",
                new RegisterRequest(email, PASSWORD), UserResponse.class).getBody();
        return new Session(user.id(), email, login(email));
    }

    public Session createAdmin() {
        String email = "admin-" + UUID.randomUUID() + "@test.com";
        User admin = users.save(new User(email, encoder.encode(PASSWORD), Role.ADMIN));
        return new Session(admin.getId(), email, login(email));
    }

    public AccountResponse openAccount(Session owner, String currency) {
        return call(HttpMethod.POST, "/api/accounts", owner.accessToken(),
                new CreateAccountRequest(currency), AccountResponse.class).getBody();
    }

    public DepositResponse deposit(Session admin, UUID accountId, long amountMinor) {
        return call(HttpMethod.POST, "/api/admin/accounts/" + accountId + "/deposit", admin.accessToken(),
                new DepositRequest(amountMinor), DepositResponse.class).getBody();
    }

    /** POST /api/transfers. Returns the raw body so error responses can be inspected too. */
    public ResponseEntity<String> transferRaw(Session caller, String idempotencyKey, Object body) {
        HttpHeaders headers = new HttpHeaders();
        if (caller != null) {
            headers.setBearerAuth(caller.accessToken());
        }
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        return rest.exchange("/api/transfers", HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
    }

    public ResponseEntity<String> transfer(Session caller, String idempotencyKey, UUID from, UUID to, long amountMinor) {
        return transferRaw(caller, idempotencyKey, new TransferRequest(from, to, amountMinor));
    }

    public TransferResponse parseTransfer(ResponseEntity<String> response) {
        try {
            return objectMapper.readValue(response.getBody(), TransferResponse.class);
        } catch (Exception e) {
            throw new IllegalStateException("Not a transfer response: " + response.getBody(), e);
        }
    }

    public long balanceOf(Session owner, UUID accountId) {
        return call(HttpMethod.GET, "/api/accounts/" + accountId, owner.accessToken(), null,
                AccountResponse.class).getBody().balanceMinor();
    }

    /** A customer with one funded account, ready to send money. */
    public record FundedAccount(Session owner, AccountResponse account) {
        public UUID id() {
            return account.id();
        }
    }

    public FundedAccount fundedAccount(Session admin, String currency, long balanceMinor) {
        Session owner = registerCustomer();
        AccountResponse account = openAccount(owner, currency);
        if (balanceMinor > 0) {
            deposit(admin, account.id(), balanceMinor);
        }
        return new FundedAccount(owner, account);
    }

    private String login(String email) {
        return rest.postForEntity("/api/auth/login", new LoginRequest(email, PASSWORD), TokenResponse.class)
                .getBody().accessToken();
    }
}
