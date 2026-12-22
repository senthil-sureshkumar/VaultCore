package com.vaultcore.auth;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Test-only endpoints (lives in src/test, never shipped) used to exercise the security rules. */
@RestController
class TestProtectedController {

    @GetMapping("/api/test/secured")
    String secured() {
        return "ok";
    }

    @GetMapping("/api/admin/ping")
    String adminOnly() {
        return "admin-ok";
    }
}
