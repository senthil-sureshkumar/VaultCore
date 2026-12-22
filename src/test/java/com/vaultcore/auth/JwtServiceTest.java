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
    void shortSecretIsRefusedAtStartup() {
        assertThatThrownBy(() -> serviceAt(T0, "too-short")).isInstanceOf(IllegalStateException.class);
    }
}
