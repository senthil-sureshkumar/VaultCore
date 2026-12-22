package com.vaultcore.ledger;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;

/** Amount in minor units (paise/cents). The cap keeps balance sums far away from long overflow. */
public record DepositRequest(@Positive @Max(1_000_000_000_00L) long amountMinor) {
}
