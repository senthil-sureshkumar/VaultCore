package com.vaultcore.ratelimit;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Limits are "requests allowed per window". Configurable so tests can run with limiting off
 * (many logins from one address) or very low (to trigger it).
 */
@ConfigurationProperties(prefix = "vaultcore.rate-limit")
public record RateLimitProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("1m") Duration window,
        @DefaultValue("10") int loginPerIp,
        @DefaultValue("5") int loginPerEmail,
        @DefaultValue("20") int transferPerUser,
        @DefaultValue("30") int lookupPerUser) {
}
