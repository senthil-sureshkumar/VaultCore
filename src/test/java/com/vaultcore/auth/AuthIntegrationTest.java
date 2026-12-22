package com.vaultcore.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.vaultcore.auth.dto.LoginRequest;
import com.vaultcore.auth.dto.RefreshRequest;
import com.vaultcore.auth.dto.RegisterRequest;
import com.vaultcore.auth.dto.TokenResponse;
import com.vaultcore.auth.dto.UserResponse;
import com.vaultcore.common.exception.ApiError;
import com.vaultcore.support.AbstractIntegrationTest;
import com.vaultcore.user.Role;
import com.vaultcore.user.User;
import com.vaultcore.user.UserRepository;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

class AuthIntegrationTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "S3cure-pass!";

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private JdbcTemplate jdbc;

    private static String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@test.com";
    }

    private ResponseEntity<UserResponse> register(String email) {
        return rest.postForEntity("/api/auth/register", new RegisterRequest(email, PASSWORD), UserResponse.class);
    }

    private ResponseEntity<TokenResponse> login(String email, String password) {
        return rest.postForEntity("/api/auth/login", new LoginRequest(email, password), TokenResponse.class);
    }

    private TokenResponse registerAndLogin() {
        String email = uniqueEmail();
        register(email);
        return login(email, PASSWORD).getBody();
    }

    private ResponseEntity<String> get(String path, String accessToken) {
        HttpHeaders headers = new HttpHeaders();
        if (accessToken != null) {
            headers.setBearerAuth(accessToken);
        }
        return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }

    // ---------- registration ----------

    @Test
    void registerCreatesCustomerAndNeverReturnsPassword() {
        String email = uniqueEmail();

        ResponseEntity<String> response = rest.postForEntity("/api/auth/register",
                new RegisterRequest(email, PASSWORD), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).contains("CUSTOMER").doesNotContain("password").doesNotContain(PASSWORD);
    }

    @Test
    void passwordIsStoredAsBCryptHash() {
        String email = uniqueEmail();
        register(email);

        String stored = jdbc.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class, email);

        assertThat(stored).startsWith("$2").isNotEqualTo(PASSWORD);
    }

    @Test
    void clientCannotChooseOwnRole() {
        String email = uniqueEmail();

        ResponseEntity<UserResponse> response = rest.postForEntity("/api/auth/register",
                Map.of("email", email, "password", PASSWORD, "role", "ADMIN"), UserResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody().role()).isEqualTo(Role.CUSTOMER);
    }

    @Test
    void duplicateEmailIsRejectedCaseInsensitively() {
        String email = uniqueEmail();
        register(email);

        ResponseEntity<ApiError> response = rest.postForEntity("/api/auth/register",
                new RegisterRequest(email.toUpperCase(), PASSWORD), ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void invalidInputReturns400WithFieldErrors() {
        ResponseEntity<ApiError> response = rest.postForEntity("/api/auth/register",
                new RegisterRequest("not-an-email", "short"), ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().fieldErrors()).containsKeys("email", "password");
    }

    @Test
    void malformedJsonReturns400WithoutLeakingDetails() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);

        ResponseEntity<String> response = rest.postForEntity("/api/auth/register",
                new HttpEntity<>("{ not json", headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).doesNotContain("Exception").doesNotContain("at com.");
    }

    // ---------- login ----------

    @Test
    void loginReturnsAccessAndRefreshTokens() {
        String email = uniqueEmail();
        register(email);

        ResponseEntity<TokenResponse> response = login(email, PASSWORD);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().accessToken()).isNotBlank();
        assertThat(response.getBody().refreshToken()).isNotBlank();
        assertThat(response.getBody().expiresInSeconds()).isEqualTo(900);
    }

    @Test
    void wrongPasswordAndUnknownEmailGiveIdenticalResponses() {
        String email = uniqueEmail();
        register(email);

        ResponseEntity<ApiError> wrongPassword = rest.postForEntity("/api/auth/login",
                new LoginRequest(email, "wrong-password"), ApiError.class);
        ResponseEntity<ApiError> unknownEmail = rest.postForEntity("/api/auth/login",
                new LoginRequest(uniqueEmail(), PASSWORD), ApiError.class);

        assertThat(wrongPassword.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(unknownEmail.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(wrongPassword.getBody().message()).isEqualTo(unknownEmail.getBody().message());
    }

    // ---------- protected endpoints and roles ----------

    @Test
    void protectedEndpointWithoutTokenIs401() {
        assertThat(get("/api/test/secured", null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void protectedEndpointWithValidTokenIs200() {
        TokenResponse tokens = registerAndLogin();

        assertThat(get("/api/test/secured", tokens.accessToken()).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void tamperedTokenIs401() {
        TokenResponse tokens = registerAndLogin();

        assertThat(get("/api/test/secured", tokens.accessToken() + "x").getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void customerCannotReachAdminEndpoint() {
        TokenResponse tokens = registerAndLogin();

        assertThat(get("/api/admin/ping", tokens.accessToken()).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void adminCanReachAdminEndpoint() {
        String email = uniqueEmail();
        users.save(new User(email, encoder.encode(PASSWORD), Role.ADMIN));
        TokenResponse tokens = login(email, PASSWORD).getBody();

        assertThat(get("/api/admin/ping", tokens.accessToken()).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void healthStaysPublic() {
        assertThat(get("/api/health", null).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    // ---------- refresh tokens ----------

    @Test
    void refreshIssuesNewPairAndStoresOnlyHash() {
        TokenResponse first = registerAndLogin();

        ResponseEntity<TokenResponse> response = rest.postForEntity("/api/auth/refresh",
                new RefreshRequest(first.refreshToken()), TokenResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().refreshToken()).isNotEqualTo(first.refreshToken());
        Integer rawStored = jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE token_hash = ?",
                Integer.class, first.refreshToken());
        assertThat(rawStored).isZero();
    }

    @Test
    void reusingARotatedRefreshTokenIs401AndKillsTheWholeSession() {
        TokenResponse first = registerAndLogin();
        TokenResponse second = rest.postForEntity("/api/auth/refresh",
                new RefreshRequest(first.refreshToken()), TokenResponse.class).getBody();

        ResponseEntity<ApiError> replay = rest.postForEntity("/api/auth/refresh",
                new RefreshRequest(first.refreshToken()), ApiError.class);
        ResponseEntity<ApiError> newestNowDead = rest.postForEntity("/api/auth/refresh",
                new RefreshRequest(second.refreshToken()), ApiError.class);

        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(newestNowDead.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void unknownRefreshTokenIs401() {
        ResponseEntity<ApiError> response = rest.postForEntity("/api/auth/refresh",
                new RefreshRequest("does-not-exist"), ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void logoutRevokesRefreshToken() {
        TokenResponse tokens = registerAndLogin();

        ResponseEntity<Void> logout = rest.postForEntity("/api/auth/logout",
                new RefreshRequest(tokens.refreshToken()), Void.class);
        ResponseEntity<ApiError> afterLogout = rest.postForEntity("/api/auth/refresh",
                new RefreshRequest(tokens.refreshToken()), ApiError.class);

        assertThat(logout.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(afterLogout.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
