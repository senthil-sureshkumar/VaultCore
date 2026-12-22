package com.vaultcore.ledger;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Admin-only (the /api/admin/** rule in SecurityConfig). Read-only integrity check of the ledger. */
@RestController
@RequestMapping("/api/admin/reconciliation")
public class ReconciliationController {

    private final LedgerEntryRepository ledger;

    public ReconciliationController(LedgerEntryRepository ledger) {
        this.ledger = ledger;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public ReconciliationReport reconcile() {
        var mismatches = ledger.findBalanceMismatches();
        var unbalanced = ledger.findUnbalancedTransferIds();
        return new ReconciliationReport(mismatches.isEmpty() && unbalanced.isEmpty(), mismatches, unbalanced);
    }
}
