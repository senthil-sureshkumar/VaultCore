package com.vaultcore.ledger;

import java.time.Instant;
import java.util.UUID;

/**
 * One line of an account's statement. "counterpartyAccountNumber" is the account on the other side
 * of the transfer (for a deposit that is the bank's system account). Boxed types because Hibernate
 * builds this directly from a JPQL "select new" query.
 */
public record TransactionView(Long id, UUID transferId, Direction direction, Long amountMinor, String currency,
                              String counterpartyAccountNumber, Instant createdAt) {
}
