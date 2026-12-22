package com.vaultcore.transfer.dto;

import com.vaultcore.transfer.Transfer;
import com.vaultcore.transfer.TransferStatus;
import java.time.Instant;
import java.util.UUID;

public record TransferResponse(UUID id, UUID fromAccountId, UUID toAccountId, long amountMinor, String currency,
                               TransferStatus status, Instant createdAt) {

    public static TransferResponse from(Transfer t) {
        return new TransferResponse(t.getId(), t.getFromAccountId(), t.getToAccountId(), t.getAmount(),
                t.getCurrency(), t.getStatus(), t.getCreatedAt());
    }
}
