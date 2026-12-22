package com.vaultcore.auth;

import com.vaultcore.user.Role;
import com.vaultcore.user.User;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

    private static final String ROLE_CLAIM = "role";
    private static final String ALGORITHM = "HS256";

    private final SecretKey key;
    private final JwtProperties properties;
    private final Clock clock;

    public JwtService(JwtProperties properties, Clock clock) {
        byte[] secretBytes = properties.secret().getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < 32) {
            // HS256 needs a 256-bit key; fail at startup rather than run with a weak secret.
            throw new IllegalStateException("vaultcore.jwt.secret must be at least 32 bytes");
        }
        this.key = Keys.hmacShaKeyFor(secretBytes);
        this.properties = properties;
        this.clock = clock;
    }

    public String generateAccessToken(User user) {
        Instant now = clock.instant();
        return Jwts.builder()
                .subject(user.getId().toString())
                .claim(ROLE_CLAIM, user.getRole().name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(properties.accessTtl())))
                // Pinned on purpose: without an explicit algorithm JJWT picks HS256/384/512 from the
                // key LENGTH, so changing the secret would silently change the token format.
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    /**
     * Verifies signature and expiry, then returns who the token belongs to.
     *
     * @throws JwtException if the token is tampered with, expired or malformed
     */
    public AuthenticatedUser parseAccessToken(String token) {
        var jws = Jwts.parser()
                .verifyWith(key)
                .clock(() -> Date.from(clock.instant()))
                .build()
                .parseSignedClaims(token);
        // Only accept the algorithm we issue. Anything else is not one of our tokens.
        if (!ALGORITHM.equals(jws.getHeader().getAlgorithm())) {
            throw new JwtException("Unexpected signing algorithm");
        }
        var claims = jws.getPayload();
        try {
            return new AuthenticatedUser(UUID.fromString(claims.getSubject()),
                    Role.valueOf(claims.get(ROLE_CLAIM, String.class)));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new JwtException("Invalid token claims", e);
        }
    }

    public long accessTokenTtlSeconds() {
        return properties.accessTtl().toSeconds();
    }
}
