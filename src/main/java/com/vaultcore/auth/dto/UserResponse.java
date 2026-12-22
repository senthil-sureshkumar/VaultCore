package com.vaultcore.auth.dto;

import com.vaultcore.user.Role;
import com.vaultcore.user.User;
import java.util.UUID;

/** What we return about a user. Deliberately has no password hash. */
public record UserResponse(UUID id, String email, Role role) {

    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getRole());
    }
}
