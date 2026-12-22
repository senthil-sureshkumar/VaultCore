package com.vaultcore.transfer.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.UUID;

/** Amount is in minor units (paise/cents). The cap keeps balance arithmetic far from long overflow. */
public record TransferRequest(
        @NotNull UUID fromAccountId,
        @NotNull UUID toAccountId,
        @Positive @Max(1_000_000_000_00L) long amountMinor) {
}
