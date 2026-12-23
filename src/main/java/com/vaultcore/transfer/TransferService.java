package com.vaultcore.transfer;

import com.vaultcore.account.Account;
import com.vaultcore.account.AccountRepository;
import com.vaultcore.account.AccountStatus;
import com.vaultcore.audit.AuditActions;
import com.vaultcore.audit.AuditService;
import com.vaultcore.common.exception.ApiException;
import com.vaultcore.ledger.Direction;
import com.vaultcore.ledger.LedgerEntry;
import com.vaultcore.ledger.LedgerEntryRepository;
import com.vaultcore.transfer.dto.TransferOutcome;
import com.vaultcore.transfer.dto.TransferRequest;
import com.vaultcore.transfer.dto.TransferResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moves money between two accounts: validated, idempotent, double-entry, safe under concurrency.
 *
 * Order of the steps matters; each one exists for a reason (see the numbered comments).
 */
@Service
public class TransferService {

    private final AccountRepository accounts;
    private final TransferRepository transfers;
    private final LedgerEntryRepository ledger;
    private final AuditService audit;

    public TransferService(AccountRepository accounts, TransferRepository transfers, LedgerEntryRepository ledger,
                           AuditService audit) {
        this.accounts = accounts;
        this.transfers = transfers;
        this.ledger = ledger;
        this.audit = audit;
    }

    /**
     * One database transaction (default isolation READ COMMITTED): everything below commits together
     * or, on any RuntimeException (ApiException is one), rolls back together.
     */
    @Transactional
    public TransferOutcome transfer(UUID callerId, String idempotencyKey, TransferRequest request) {
        UUID fromId = request.fromAccountId();
        UUID toId = request.toAccountId();
        long amount = request.amountMinor();

        // 1. Cheap check that needs no database.
        if (fromId.equals(toId)) {
            throw unprocessable("Cannot transfer to the same account");
        }

        // 2. Replay check BEFORE anything else, so a retry gets its original answer even if the
        //    accounts changed since (e.g. frozen). No locks taken yet: replays are cheap.
        String requestHash = hash(fromId, toId, amount);
        Optional<TransferOutcome> replay = findReplay(callerId, idempotencyKey, requestHash);
        if (replay.isPresent()) {
            return replay.get();
        }

        // 3. Ownership check WITHOUT a lock. A stranger never gets to lock someone else's source
        //    account, and "not yours" looks exactly like "does not exist" (404).
        //    Uses exists...() on purpose: loading the Account here would cache it with a pre-lock
        //    balance, and step 4 would then silently return that stale copy (a double-spend bug).
        if (!accounts.existsByIdAndOwnerId(fromId, callerId)) {
            throw accountNotFound();
        }
        if (!accounts.existsById(toId)) {
            throw accountNotFound();
        }

        // 4. Lock both rows, LOWER ID FIRST. Every transfer takes locks in the same global order,
        //    so two transfers can never each hold what the other is waiting for (no deadlock).
        //    From here until commit, nobody else can change these two balances.
        UUID firstId = fromId.compareTo(toId) < 0 ? fromId : toId;
        UUID secondId = firstId.equals(fromId) ? toId : fromId;
        Account first = accounts.findByIdForUpdate(firstId).orElseThrow(TransferService::accountNotFound);
        Account second = accounts.findByIdForUpdate(secondId).orElseThrow(TransferService::accountNotFound);
        Account source = firstId.equals(fromId) ? first : second;
        Account destination = firstId.equals(fromId) ? second : first;

        // 5. Replay check AGAIN, now that we hold the locks. If an identical request was running at the
        //    same moment, it held these locks, finished and committed while we waited. We now see its
        //    transfer (READ COMMITTED shows committed data) and answer with it instead of paying twice.
        replay = findReplay(callerId, idempotencyKey, requestHash);
        if (replay.isPresent()) {
            return replay.get();
        }

        // 6. Business rules, checked on the LOCKED rows, so the balance we read cannot change under us.
        if (destination.isSystem()) {
            throw unprocessable("Cannot transfer to a system account");
        }
        if (source.getStatus() != AccountStatus.ACTIVE || destination.getStatus() != AccountStatus.ACTIVE) {
            throw unprocessable("Both accounts must be active");
        }
        if (!source.getCurrency().equals(destination.getCurrency())) {
            throw unprocessable("Currency mismatch between accounts");
        }
        if (source.getCachedBalance() < amount) {
            throw unprocessable("Insufficient funds");
        }

        // 7. Record the transfer. The DB unique constraint (initiated_by, idempotency_key) is the final
        //    referee: if a request with the same key but DIFFERENT accounts slipped past both checks
        //    (so it locked different rows), this insert fails for the loser.
        Transfer transfer;
        try {
            transfer = transfers.saveAndFlush(new Transfer(idempotencyKey, callerId, requestHash, fromId, toId,
                    amount, source.getCurrency(), TransferStatus.COMPLETED));
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, "A request with this Idempotency-Key is in progress, retry");
        }

        // 8. Double-entry: one DEBIT and one CREDIT, same amount, same transfer.
        ledger.save(new LedgerEntry(transfer.getId(), fromId, Direction.DEBIT, amount, transfer.getCurrency()));
        ledger.save(new LedgerEntry(transfer.getId(), toId, Direction.CREDIT, amount, transfer.getCurrency()));

        // 9. Update the cached balances (atomic SQL; safe because we hold the locks and checked the balance).
        accounts.addToBalance(fromId, -amount);
        accounts.addToBalance(toId, amount);

        // 10. Audit row in the SAME transaction: it exists if and only if the money really moved.
        audit.record(callerId, AuditActions.TRANSFER_COMPLETED, "TRANSFER", transfer.getId().toString(),
                Map.of("fromAccountId", fromId.toString(), "toAccountId", toId.toString(),
                        "amountMinor", amount, "currency", transfer.getCurrency()));

        return new TransferOutcome(TransferResponse.from(transfer), false);
    }

    /**
     * Same key + same request = return the original (replayed). Same key + different request = reject:
     * the client is reusing a key by mistake and silently ignoring its new request would be dangerous.
     */
    private Optional<TransferOutcome> findReplay(UUID callerId, String idempotencyKey, String requestHash) {
        return transfers.findByInitiatedByAndIdempotencyKey(callerId, idempotencyKey).map(existing -> {
            if (!existing.getRequestHash().equals(requestHash)) {
                throw unprocessable("Idempotency-Key was already used with a different request");
            }
            return new TransferOutcome(TransferResponse.from(existing), true);
        });
    }

    /** Fingerprint of what the request means (not the raw JSON, which could differ in spacing/order). */
    private static String hash(UUID from, UUID to, long amount) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((from + "|" + to + "|" + amount).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ApiException accountNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "Account not found");
    }

    private static ApiException unprocessable(String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, message);
    }
}
