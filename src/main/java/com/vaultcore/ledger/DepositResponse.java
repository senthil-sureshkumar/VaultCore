package com.vaultcore.ledger;

import java.util.UUID;

public record DepositResponse(UUID transferId, UUID accountId, long amountMinor, long balanceMinor) {
}
