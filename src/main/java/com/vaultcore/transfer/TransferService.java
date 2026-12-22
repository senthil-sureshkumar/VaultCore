package com.vaultcore.transfer;

import com.vaultcore.account.AccountRepository;
import com.vaultcore.ledger.LedgerEntryRepository;
import com.vaultcore.transfer.dto.TransferOutcome;
import com.vaultcore.transfer.dto.TransferRequest;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * YOUR FILE. This is the heart of VaultCore: validation, idempotency, locking, double-entry.
 *
 * The spec and the edge cases are in docs/phase4-transfer-spec.md.
 * The tests that must go green are TransferIntegrationTest and TransferConcurrencyTest.
 *
 * Building blocks that already exist:
 *   AccountRepository.findByIdAndOwnerId(...)   ownership check in the query
 *   AccountRepository.addToBalance(id, delta)   atomic "balance = balance + delta" in one SQL statement
 *   TransferRepository / LedgerEntryRepository  plain save() / findByTransferId(); add your own queries
 *   ApiException(HttpStatus, message)           becomes the JSON error response
 *   LedgerEntry, Transfer entities              see DepositService for a finished, simpler example
 */
@Service
public class TransferService {

    private final AccountRepository accounts;
    private final TransferRepository transfers;
    private final LedgerEntryRepository ledger;

    public TransferService(AccountRepository accounts, TransferRepository transfers, LedgerEntryRepository ledger) {
        this.accounts = accounts;
        this.transfers = transfers;
        this.ledger = ledger;
    }

    public TransferOutcome transfer(UUID callerId, String idempotencyKey, TransferRequest request) {
        throw new UnsupportedOperationException("Phase 4: you write this");
    }
}
