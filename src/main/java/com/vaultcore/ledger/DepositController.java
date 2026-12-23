package com.vaultcore.ledger;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.vaultcore.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Admin-only via the /api/admin/** rule in SecurityConfig. */
@RestController
@RequestMapping("/api/admin/accounts")
@Tag(name = "Admin", description = "Admin-only: deposits, reconciliation and the audit log")
public class DepositController {

    private final DepositService depositService;

    public DepositController(DepositService depositService) {
        this.depositService = depositService;
    }

    @Operation(summary = "Deposit money from the bank into a customer account")
    @PostMapping("/{accountId}/deposit")
    public DepositResponse deposit(@AuthenticationPrincipal AuthenticatedUser admin, @PathVariable UUID accountId,
                                   @Valid @RequestBody DepositRequest request) {
        return depositService.deposit(admin.userId(), accountId, request.amountMinor());
    }
}
