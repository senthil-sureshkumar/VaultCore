package com.vaultcore.common.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfig {

    /** Injecting a Clock (instead of calling Instant.now()) lets tests control time. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
