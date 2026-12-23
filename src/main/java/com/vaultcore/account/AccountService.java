package com.vaultcore.account;

import com.vaultcore.account.dto.AccountLookupResponse;
import com.vaultcore.account.dto.AccountResponse;
import com.vaultcore.audit.AuditActions;
import com.vaultcore.audit.AuditService;
import com.vaultcore.common.exception.ApiException;
import java.security.SecureRandom;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

    private final AccountRepository accounts;
    private final AuditService audit;
    private final SecureRandom random = new SecureRandom();

    public AccountService(AccountRepository accounts, AuditService audit) {
        this.accounts = accounts;
        this.audit = audit;
    }

    @Transactional
    public AccountResponse create(UUID ownerId, String currency) {
        Account account = accounts.save(new Account(ownerId, newAccountNumber(), currency));
        audit.record(ownerId, AuditActions.ACCOUNT_CREATED, "ACCOUNT", account.getId().toString(),
                Map.of("currency", currency));
        return AccountResponse.from(account);
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> listOwnedBy(UUID ownerId) {
        return accounts.findByOwnerIdOrderByCreatedAtAsc(ownerId).stream().map(AccountResponse::from).toList();
    }

    /**
     * Ownership check: a customer can only read their own accounts. Someone else's account (or a
     * system account) answers 404, not 403, so account ids cannot be probed to see what exists.
     */
    @Transactional(readOnly = true)
    public AccountResponse getOwned(UUID accountId, UUID ownerId) {
        return accounts.findByIdAndOwnerId(accountId, ownerId)
                .map(AccountResponse::from)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Account not found"));
    }

    /**
     * Finds an account by its public number so a sender can address a transfer. System (bank) accounts
     * are never discoverable: they look exactly like an account that does not exist.
     */
    @Transactional(readOnly = true)
    public AccountLookupResponse lookup(String accountNumber) {
        return accounts.findByAccountNumber(accountNumber)
                .filter(a -> !a.isSystem())
                .map(AccountLookupResponse::from)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Account not found"));
    }

    /** "VC" + 12 random digits. The unique constraint is the real guarantee; the loop just avoids a rare clash. */
    private String newAccountNumber() {
        for (int attempt = 0; attempt < 5; attempt++) {
            String number = "VC" + String.format("%012d", random.nextLong(1_000_000_000_000L));
            if (!accounts.existsByAccountNumber(number)) {
                return number;
            }
        }
        throw new IllegalStateException("Could not generate a unique account number");
    }
}
