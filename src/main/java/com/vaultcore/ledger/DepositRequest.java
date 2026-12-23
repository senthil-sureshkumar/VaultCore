package com.vaultcore.ledger;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;

/** Amount in minor units (paise/cents). The cap keeps balance sums far away from long overflow. */
public record DepositRequest(
        @Schema(description = "Amount in minor units (paise or cents): 500000 means 5,000.00", example = "500000")
        @Positive @Max(1_000_000_000_00L) long amountMinor) {
}
