package com.vaultcore.ledger;

import java.util.List;
import java.util.UUID;

public record ReconciliationReport(boolean healthy, List<BalanceMismatch> balanceMismatches,
                                   List<UUID> unbalancedTransfers) {
}
