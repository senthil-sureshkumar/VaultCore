package com.vaultcore.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vaultcore.audit.AuditService;
import com.vaultcore.ratelimit.RateLimitFilter;
import com.vaultcore.ratelimit.RateLimitProperties;
import com.vaultcore.ratelimit.RateLimiter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties({JwtProperties.class, RateLimitProperties.class})
public class SecurityConfig {

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, JwtService jwtService,
                                           RestSecurityErrorHandlers errorHandlers, RateLimiter rateLimiter,
                                           RateLimitProperties rateLimitProperties, AuditService auditService,
                                           ObjectMapper objectMapper) throws Exception {
        http
                // CSRF protects cookie-based sessions. We use a Bearer header and no cookies, so it is off.
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/health", "/api/auth/**", "/error").permitAll()
                        // API docs: public in development. Turn off in production with API_DOCS_ENABLED=false (then these 404).
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(errorHandlers)
                        .accessDeniedHandler(errorHandlers))
                .addFilterBefore(new JwtAuthenticationFilter(jwtService), UsernamePasswordAuthenticationFilter.class)
                // After the JWT filter, so the rate limiter already knows who is calling.
                .addFilterAfter(new RateLimitFilter(rateLimiter, rateLimitProperties, auditService, objectMapper),
                        JwtAuthenticationFilter.class);
        return http.build();
    }

    /** BCrypt: slow on purpose and salted automatically, so leaked hashes are expensive to crack. */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
