package com.vaultcore.ledger;

import com.vaultcore.account.Account;
import com.vaultcore.account.AccountRepository;
import com.vaultcore.account.AccountStatus;
import com.vaultcore.audit.AuditActions;
import com.vaultcore.audit.AuditService;
import com.vaultcore.common.exception.ApiException;
import com.vaultcore.transfer.Transfer;
import com.vaultcore.transfer.TransferRepository;
import com.vaultcore.transfer.TransferStatus;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Puts money into the system: the bank's system account is debited, the customer is credited.
 * It is still double-entry, so the books always balance.
 *
 * Deliberately simple: a deposit only ever ADDS to a customer balance, so it cannot overdraw
 * and needs no locking. It has no Idempotency-Key, so an admin retry would deposit twice.
 * (Customer transfers, built in Phase 4, do not get that shortcut.)
 */
@Service
public class DepositService {

    private final AccountRepository accounts;
    private final TransferRepository transfers;
    private final LedgerEntryRepository ledger;
    private final AuditService audit;

    public DepositService(AccountRepository accounts, TransferRepository transfers, LedgerEntryRepository ledger,
                          AuditService audit) {
        this.accounts = accounts;
        this.transfers = transfers;
        this.ledger = ledger;
        this.audit = audit;
    }

    @Transactional
    public DepositResponse deposit(UUID adminId, UUID accountId, long amountMinor) {
        Account target = accounts.findById(accountId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Account not found"));
        if (target.isSystem()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Cannot deposit into a system account");
        }
        if (target.getStatus() != AccountStatus.ACTIVE) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Account is not active");
        }
        Account source = accounts.findBySystemTrueAndCurrency(target.getCurrency())
                .orElseThrow(() -> new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "No funding account for currency " + target.getCurrency()));

        Transfer transfer = transfers.save(new Transfer("deposit-" + UUID.randomUUID(), adminId, "deposit",
                source.getId(), target.getId(), amountMinor, target.getCurrency(), TransferStatus.COMPLETED));

        // The two halves of double-entry: one debit, one credit, same amount, same transaction.
        ledger.save(new LedgerEntry(transfer.getId(), source.getId(), Direction.DEBIT, amountMinor, target.getCurrency()));
        ledger.save(new LedgerEntry(transfer.getId(), target.getId(), Direction.CREDIT, amountMinor, target.getCurrency()));

        accounts.addToBalance(source.getId(), -amountMinor);
        accounts.addToBalance(target.getId(), amountMinor);

        audit.record(adminId, AuditActions.DEPOSIT, "TRANSFER", transfer.getId().toString(),
                Map.of("accountId", target.getId().toString(), "amountMinor", amountMinor,
                        "currency", target.getCurrency()));
        long newBalance = accounts.findById(target.getId()).orElseThrow().getCachedBalance();
        return new DepositResponse(transfer.getId(), target.getId(), amountMinor, newBalance);
    }
}
