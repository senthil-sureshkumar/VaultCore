package com.vaultcore.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.vaultcore.auth.dto.UserResponse;
import com.vaultcore.support.AbstractIntegrationTest;
import com.vaultcore.support.TestApi;
import com.vaultcore.support.TestApi.Session;
import com.vaultcore.user.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class MeIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestApi api;

    @Test
    void returnsTheCallersOwnIdentityWithoutAnyPasswordData() {
        Session alice = api.registerCustomer();

        ResponseEntity<String> raw = api.call(HttpMethod.GET, "/api/me", alice.accessToken(), null, String.class);
        UserResponse me = api.call(HttpMethod.GET, "/api/me", alice.accessToken(), null, UserResponse.class).getBody();

        assertThat(raw.getBody()).doesNotContain("password").doesNotContain("hash");
        assertThat(me.id()).isEqualTo(alice.userId());
        assertThat(me.email()).isEqualTo(alice.email());
        assertThat(me.role()).isEqualTo(Role.CUSTOMER);
    }

    @Test
    void reportsAnAdminAsAdmin() {
        Session admin = api.createAdmin();

        UserResponse me = api.call(HttpMethod.GET, "/api/me", admin.accessToken(), null, UserResponse.class).getBody();

        assertThat(me.role()).isEqualTo(Role.ADMIN);
    }

    @Test
    void requiresLogin() {
        assertThat(api.call(HttpMethod.GET, "/api/me", null, null, String.class).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
