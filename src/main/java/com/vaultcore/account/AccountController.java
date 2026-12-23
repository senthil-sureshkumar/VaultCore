package com.vaultcore.account;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.vaultcore.account.dto.AccountLookupResponse;
import com.vaultcore.account.dto.AccountResponse;
import com.vaultcore.account.dto.CreateAccountRequest;
import com.vaultcore.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/accounts")
@Tag(name = "Accounts", description = "Open and view your own bank accounts")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    /** The owner always comes from the verified JWT, never from the request body. */
    @Operation(summary = "Open a new account in INR, USD or EUR")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AccountResponse create(@AuthenticationPrincipal AuthenticatedUser user,
                                  @Valid @RequestBody CreateAccountRequest request) {
        return accountService.create(user.userId(), request.currency());
    }

    @Operation(summary = "List my accounts with balances")
    @GetMapping
    public List<AccountResponse> list(@AuthenticationPrincipal AuthenticatedUser user) {
        return accountService.listOwnedBy(user.userId());
    }

    /** Rate limited per user (see RateLimitFilter): otherwise it could be used to enumerate account numbers. */
    @Operation(summary = "Find an account by its number (to address a transfer)")
    @GetMapping("/lookup")
    public AccountLookupResponse lookup(
            @RequestParam @Pattern(regexp = "VC\\d{12}", message = "must look like VC followed by 12 digits")
            String accountNumber) {
        return accountService.lookup(accountNumber);
    }

    @Operation(summary = "Get one of my accounts")
    @GetMapping("/{id}")
    public AccountResponse get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return accountService.getOwned(id, user.userId());
    }
}
