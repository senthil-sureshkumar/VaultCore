package com.vaultcore.account.dto;

import com.vaultcore.account.Account;
import com.vaultcore.account.AccountStatus;
import java.util.UUID;

/**
 * What a sender may learn about someone else's account: just enough to address a transfer and to
 * warn about a currency mismatch. No owner, no balance.
 */
public record AccountLookupResponse(UUID id, String accountNumber, String currency, AccountStatus status) {

    public static AccountLookupResponse from(Account a) {
        return new AccountLookupResponse(a.getId(), a.getAccountNumber(), a.getCurrency(), a.getStatus());
    }
}
