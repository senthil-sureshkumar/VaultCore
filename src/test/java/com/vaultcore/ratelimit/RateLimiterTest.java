package com.vaultcore.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

/** Unit test: what happens when Redis is down. (Normal counting is covered by RateLimitIntegrationTest.) */
class RateLimiterTest {

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void failsOpenWhenRedisIsUnavailable() {
        StringRedisTemplate broken = mock(StringRedisTemplate.class);
        when(broken.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenThrow(new RuntimeException("connection refused"));

        RateLimitResult result = new RateLimiter(broken).hit("login:ip:1.2.3.4", 5, Duration.ofMinutes(1));

        assertThat(result.allowed()).isTrue();
    }

    @Test
    void firstRejectionIsExactlyTheRequestAfterTheLimit() {
        assertThat(new RateLimitResult(false, 6, 5, 10).firstRejection()).isTrue();
        assertThat(new RateLimitResult(false, 7, 5, 10).firstRejection()).isFalse();
        assertThat(new RateLimitResult(true, 5, 5, 10).firstRejection()).isFalse();
    }
}
