package com.vaultcore.account.dto;

import com.vaultcore.account.Account;
import com.vaultcore.account.AccountStatus;
import java.util.UUID;

/** balanceMinor is in minor units: 12345 = 123.45 INR. Clients format it for display. */
public record AccountResponse(UUID id, String accountNumber, String currency, AccountStatus status,
                              long balanceMinor) {

    public static AccountResponse from(Account a) {
        return new AccountResponse(a.getId(), a.getAccountNumber(), a.getCurrency(), a.getStatus(),
                a.getCachedBalance());
    }
}
