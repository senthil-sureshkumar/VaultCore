package com.vaultcore.transfer.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.UUID;

/** Amount is in minor units (paise/cents). The cap keeps balance arithmetic far from long overflow. */
public record TransferRequest(
        @NotNull UUID fromAccountId,
        @NotNull UUID toAccountId,
        @Schema(description = "Amount in minor units (paise or cents): 25000 means 250.00", example = "25000")
        @Positive @Max(1_000_000_000_00L) long amountMinor) {
}
