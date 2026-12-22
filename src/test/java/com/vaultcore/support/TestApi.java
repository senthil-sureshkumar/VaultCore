package com.vaultcore.support;

import com.vaultcore.account.dto.AccountResponse;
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

    private String login(String email) {
        return rest.postForEntity("/api/auth/login", new LoginRequest(email, PASSWORD), TokenResponse.class)
                .getBody().accessToken();
    }
}
