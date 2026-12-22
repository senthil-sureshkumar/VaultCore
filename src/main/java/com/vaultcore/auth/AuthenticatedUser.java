package com.vaultcore.auth;

import com.vaultcore.user.Role;
import java.util.UUID;

/** Who is calling: this is the "principal" stored in the SecurityContext after the JWT is verified. */
public record AuthenticatedUser(UUID userId, Role role) {
}
