package com.vaultcore.auth;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.vaultcore.auth.dto.UserResponse;
import com.vaultcore.common.exception.ApiException;
import com.vaultcore.user.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** "Who am I?" The access token only carries an id and a role; the app also wants the email. */
@RestController
@RequestMapping("/api/me")
@Tag(name = "Authentication", description = "Register, sign in, refresh and sign out")
public class MeController {

    private final UserRepository users;

    public MeController(UserRepository users) {
        this.users = users;
    }

    @Operation(summary = "Show who is signed in")
    @GetMapping
    public UserResponse me(@AuthenticationPrincipal AuthenticatedUser caller) {
        return users.findById(caller.userId())
                .filter(u -> u.isEnabled())
                .map(UserResponse::from)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Authentication required"));
    }
}
