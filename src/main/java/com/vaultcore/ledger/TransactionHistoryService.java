package com.vaultcore.ledger;

import com.vaultcore.account.AccountRepository;
import com.vaultcore.common.exception.ApiException;
import com.vaultcore.common.web.PageResponse;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionHistoryService {

    private final AccountRepository accounts;
    private final LedgerEntryRepository ledger;

    public TransactionHistoryService(AccountRepository accounts, LedgerEntryRepository ledger) {
        this.accounts = accounts;
        this.ledger = ledger;
    }

    /** Ownership first: someone else's account (or a system account) is a plain 404. */
    @Transactional(readOnly = true)
    public PageResponse<TransactionView> history(UUID accountId, UUID callerId, int page, int size) {
        if (!accounts.existsByIdAndOwnerId(accountId, callerId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Account not found");
        }
        return PageResponse.from(ledger.findHistory(accountId, PageRequest.of(page, size)));
    }
}
