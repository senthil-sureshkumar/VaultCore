package com.vaultcore.auth;

import com.vaultcore.audit.AuditActions;
import com.vaultcore.audit.AuditService;
import com.vaultcore.auth.dto.LoginRequest;
import com.vaultcore.auth.dto.RegisterRequest;
import com.vaultcore.auth.dto.TokenResponse;
import com.vaultcore.auth.dto.UserResponse;
import com.vaultcore.common.exception.ApiException;
import com.vaultcore.common.exception.RateLimitExceededException;
import com.vaultcore.ratelimit.RateLimitProperties;
import com.vaultcore.ratelimit.RateLimitResult;
import com.vaultcore.ratelimit.RateLimiter;
import com.vaultcore.user.Role;
import com.vaultcore.user.User;
import com.vaultcore.user.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final String INVALID_CREDENTIALS = "Invalid credentials";
    private static final String INVALID_REFRESH = "Invalid refresh token";

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final JwtProperties jwtProperties;
    private final Clock clock;
    private final AuditService audit;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties rateLimitProperties;
    private final SecureRandom secureRandom = new SecureRandom();

    /** A real BCrypt hash we compare against when the email is unknown (see login()). */
    private final String dummyHash;

    public AuthService(UserRepository users, RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder,
                       JwtService jwtService, JwtProperties jwtProperties, Clock clock, AuditService audit,
                       RateLimiter rateLimiter, RateLimitProperties rateLimitProperties) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.jwtProperties = jwtProperties;
        this.clock = clock;
        this.audit = audit;
        this.rateLimiter = rateLimiter;
        this.rateLimitProperties = rateLimitProperties;
        this.dummyHash = passwordEncoder.encode("not-a-real-password");
    }

    @Transactional
    public UserResponse register(RegisterRequest request) {
        String email = normalize(request.email());
        if (users.existsByEmail(email)) {
            throw emailTaken();
        }
        // Role is always CUSTOMER here. Admins are created out-of-band, never through the public API.
        User user = new User(email, passwordEncoder.encode(request.password()), Role.CUSTOMER);
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // Two simultaneous registrations passed the check above; the DB unique constraint caught the loser.
            throw emailTaken();
        }
        audit.record(user.getId(), AuditActions.REGISTER, "USER", user.getId().toString(),
                Map.of("email", email));
        return UserResponse.from(user);
    }

    /**
     * noRollbackFor: a failed login throws ApiException, but its audit row (LOGIN_FAILURE) must still be
     * saved, so the transaction commits anyway. Without it the exception would roll the audit row back.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public TokenResponse login(LoginRequest request) {
        String email = normalize(request.email());
        enforceEmailRateLimit(email);
        Optional<User> found = users.findByEmail(email);

        // Always run BCrypt, even for unknown emails, so response time does not reveal
        // whether an account exists. Same error message for every failure, for the same reason.
        String hashToCheck = found.map(User::getPasswordHash).orElse(dummyHash);
        boolean passwordOk = passwordEncoder.matches(request.password(), hashToCheck);

        if (found.isEmpty() || !passwordOk || !found.get().isEnabled()) {
            // The client always sees the same message; the audit log records the real reason.
            String reason = found.isEmpty() ? "unknown_email" : !passwordOk ? "bad_password" : "disabled";
            audit.record(found.map(User::getId).orElse(null), AuditActions.LOGIN_FAILURE, "USER",
                    found.map(u -> u.getId().toString()).orElse(null), Map.of("email", email, "reason", reason));
            throw new ApiException(HttpStatus.UNAUTHORIZED, INVALID_CREDENTIALS);
        }
        User user = found.get();
        audit.record(user.getId(), AuditActions.LOGIN_SUCCESS, "USER", user.getId().toString(), null);
        return issueTokens(user);
    }

    /**
     * Per-email limit stops many guesses against ONE account even when they come from many IP addresses.
     * It counts every attempt for that email (known or not), so it also reveals nothing about which
     * emails exist. Tradeoff: someone can deliberately burn a victim's attempts and briefly block them.
     */
    private void enforceEmailRateLimit(String email) {
        if (!rateLimitProperties.enabled()) {
            return;
        }
        RateLimitResult result = rateLimiter.hit("login:email:" + email, rateLimitProperties.loginPerEmail(),
                rateLimitProperties.window());
        if (!result.allowed()) {
            if (result.firstRejection()) {
                audit.record(null, AuditActions.RATE_LIMITED, "LOGIN", email, Map.of("limit", result.limit()));
            }
            throw new RateLimitExceededException(result.retryAfterSeconds());
        }
    }

    /**
     * Refresh-token rotation: each refresh token works exactly once and is swapped for a new pair.
     * noRollbackFor: when we detect token reuse we must COMMIT the "revoke everything" update
     * even though we then throw; by default an exception would roll that update back.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public TokenResponse refresh(String rawRefreshToken) {
        Instant now = clock.instant();
        RefreshToken stored = refreshTokens.findByTokenHash(hash(rawRefreshToken))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, INVALID_REFRESH));

        if (refreshTokens.revoke(stored.getId(), now) == 0) {
            // Already used or revoked: either a replayed stolen token or a logged-out session.
            // Safest response is to kill every session of this user.
            refreshTokens.revokeAllForUser(stored.getUserId(), now);
            audit.record(stored.getUserId(), AuditActions.TOKEN_REUSE_DETECTED, "USER",
                    stored.getUserId().toString(), null);
            throw new ApiException(HttpStatus.UNAUTHORIZED, INVALID_REFRESH);
        }
        if (stored.getExpiresAt().isBefore(now)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, INVALID_REFRESH);
        }

        User user = users.findById(stored.getUserId())
                .filter(User::isEnabled)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, INVALID_REFRESH));
        return issueTokens(user);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        // Idempotent: unknown or already-revoked tokens are silently ignored.
        refreshTokens.findByTokenHash(hash(rawRefreshToken)).ifPresent(t -> {
            if (refreshTokens.revoke(t.getId(), clock.instant()) == 1) {
                audit.record(t.getUserId(), AuditActions.LOGOUT, "USER", t.getUserId().toString(), null);
            }
        });
    }

    private TokenResponse issueTokens(User user) {
        Instant now = clock.instant();
        String rawRefresh = newRawToken();
        refreshTokens.save(new RefreshToken(user.getId(), hash(rawRefresh),
                now.plus(jwtProperties.refreshTtl()), now));
        return TokenResponse.bearer(jwtService.generateAccessToken(user), rawRefresh,
                jwtService.accessTokenTtlSeconds());
    }

    /** 256 random bits from a cryptographically secure generator: unguessable. */
    private String newRawToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * SHA-256 (not BCrypt) is right here: the token is already 256 random bits, so there is
     * nothing to brute-force, and we need a fast deterministic hash to look it up by.
     */
    private static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static ApiException emailTaken() {
        return new ApiException(HttpStatus.CONFLICT, "Email is already registered");
    }
}
