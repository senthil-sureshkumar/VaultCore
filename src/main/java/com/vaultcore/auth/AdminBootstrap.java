package com.vaultcore.auth;

import com.vaultcore.user.Role;
import com.vaultcore.user.User;
import com.vaultcore.user.UserRepository;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * The public API can only create CUSTOMERs, so this is how the first ADMIN comes to exist:
 * set ADMIN_EMAIL and ADMIN_PASSWORD in the environment. Does nothing when they are unset.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final String email;
    private final String password;

    public AdminBootstrap(UserRepository users, PasswordEncoder passwordEncoder,
                          @Value("${vaultcore.bootstrap-admin.email:}") String email,
                          @Value("${vaultcore.bootstrap-admin.password:}") String password) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.email = email;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (email.isBlank() || password.isBlank()) {
            return;
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        if (users.existsByEmail(normalized)) {
            return;
        }
        users.save(new User(normalized, passwordEncoder.encode(password), Role.ADMIN));
        log.info("Bootstrap admin created");
    }
}
