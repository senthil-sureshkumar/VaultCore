package com.vaultcore.ledger;

import java.util.UUID;

/** An account whose cached balance disagrees with the sum of its ledger entries. */
public record BalanceMismatch(UUID accountId, Long cachedBalance, Long derivedBalance) {
}
