package com.vaultcore.auth;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vaultcore.user.Role;
import com.vaultcore.user.User;
import com.vaultcore.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Unit test with mocks: no Spring, no Docker. */
class AdminBootstrapTest {

    private final UserRepository users = mock(UserRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);

    @Test
    void createsAdminWithNormalizedEmailAndHashedPassword() {
        when(users.existsByEmail("boss@bank.com")).thenReturn(false);
        when(encoder.encode("pw-123456")).thenReturn("HASHED");

        new AdminBootstrap(users, encoder, "  Boss@Bank.com ", "pw-123456").run(null);

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        org.assertj.core.api.Assertions.assertThat(saved.getValue().getEmail()).isEqualTo("boss@bank.com");
        org.assertj.core.api.Assertions.assertThat(saved.getValue().getPasswordHash()).isEqualTo("HASHED");
        org.assertj.core.api.Assertions.assertThat(saved.getValue().getRole()).isEqualTo(Role.ADMIN);
    }

    @Test
    void doesNothingWhenNotConfigured() {
        new AdminBootstrap(users, encoder, "", "").run(null);

        verify(users, never()).save(any());
    }

    @Test
    void doesNotDuplicateAnExistingAdmin() {
        when(users.existsByEmail("boss@bank.com")).thenReturn(true);

        new AdminBootstrap(users, encoder, "boss@bank.com", "pw-123456").run(null);

        verify(users, never()).save(any());
    }
}
