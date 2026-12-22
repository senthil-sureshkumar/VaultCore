package com.vaultcore.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vaultcore.user.Role;
import com.vaultcore.user.User;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** Plain unit test: no Spring, no Docker. Time is controlled with a fixed Clock. */
class JwtServiceTest {

    private static final String SECRET = "unit-test-secret-unit-test-secret-1234";
    private static final Instant T0 = Instant.parse("2026-01-01T10:00:00Z");

    private JwtService serviceAt(Instant now, String secret) {
        var props = new JwtProperties(secret, Duration.ofMinutes(15), Duration.ofDays(7));
        return new JwtService(props, Clock.fixed(now, ZoneOffset.UTC));
    }

    private User userWithId(UUID id, Role role) {
        User user = new User("a@b.com", "hash", role);
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }

    @Test
    void tokenRoundTripKeepsUserIdAndRole() {
        UUID id = UUID.randomUUID();
        JwtService service = serviceAt(T0, SECRET);

        AuthenticatedUser parsed = service.parseAccessToken(service.generateAccessToken(userWithId(id, Role.ADMIN)));

        assertThat(parsed).isEqualTo(new AuthenticatedUser(id, Role.ADMIN));
    }

    @Test
    void tokenIsRejectedAfterItExpires() {
        String token = serviceAt(T0, SECRET).generateAccessToken(userWithId(UUID.randomUUID(), Role.CUSTOMER));

        JwtService sixteenMinutesLater = serviceAt(T0.plus(Duration.ofMinutes(16)), SECRET);

        assertThatThrownBy(() -> sixteenMinutesLater.parseAccessToken(token)).isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void tokenSignedWithAnotherSecretIsRejected() {
        String forged = serviceAt(T0, "another-secret-another-secret-1234567")
                .generateAccessToken(userWithId(UUID.randomUUID(), Role.ADMIN));

        assertThatThrownBy(() -> serviceAt(T0, SECRET).parseAccessToken(forged)).isInstanceOf(JwtException.class);
    }

    @Test
    void tokenWithExtraCharacterAppendedIsRejected() {
        JwtService service = serviceAt(T0, SECRET);
        String token = service.generateAccessToken(userWithId(UUID.randomUUID(), Role.CUSTOMER));

        assertThatThrownBy(() -> service.parseAccessToken(token + "x")).isInstanceOf(JwtException.class);
    }

    @Test
    void tokenWithAlteredPayloadIsRejected() {
        JwtService service = serviceAt(T0, SECRET);
        String token = service.generateAccessToken(userWithId(UUID.randomUUID(), Role.CUSTOMER));
        String[] parts = token.split("\\.");
        // Swap in a payload claiming ADMIN but keep the original signature.
        String forgedPayload = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("{\"sub\":\"" + UUID.randomUUID() + "\",\"role\":\"ADMIN\",\"exp\":9999999999}")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String forged = parts[0] + "." + forgedPayload + "." + parts[2];

        assertThatThrownBy(() -> service.parseAccessToken(forged)).isInstanceOf(JwtException.class);
    }

    @Test
    void appendedCharactersNeverValidateEvenWithALongSecret() {
        // 60+ byte secret: before the algorithm was pinned this silently produced HS384 tokens,
        // whose 64-char signature let the Base64 decoder ignore one dangling extra character.
        JwtService service = serviceAt(T0, "a-much-longer-secret-a-much-longer-secret-a-much-longer-secret-1234");

        for (int i = 0; i < 100; i++) {
            String token = service.generateAccessToken(userWithId(UUID.randomUUID(), Role.CUSTOMER));
            for (String suffix : new String[]{"x", "A", "-"}) {
                assertThatThrownBy(() -> service.parseAccessToken(token + suffix)).isInstanceOf(JwtException.class);
            }
        }
    }

    @Test
    void tokensSignedWithADifferentHmacAlgorithmAreRejected() {
        JwtService service = serviceAt(T0, "a-much-longer-secret-a-much-longer-secret-a-much-longer-secret-1234");
        var key = io.jsonwebtoken.security.Keys.hmacShaKeyFor(
                "a-much-longer-secret-a-much-longer-secret-a-much-longer-secret-1234"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String hs512Token = io.jsonwebtoken.Jwts.builder()
                .subject(UUID.randomUUID().toString()).claim("role", "CUSTOMER")
                .expiration(java.util.Date.from(T0.plus(Duration.ofMinutes(5))))
                .signWith(key, io.jsonwebtoken.Jwts.SIG.HS512).compact();

        assertThatThrownBy(() -> service.parseAccessToken(hs512Token)).isInstanceOf(JwtException.class);
    }

    @Test
    void shortSecretIsRefusedAtStartup() {
        assertThatThrownBy(() -> serviceAt(T0, "too-short")).isInstanceOf(IllegalStateException.class);
    }
}
