package com.vaultcore.ledger;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Admin-only (the /api/admin/** rule in SecurityConfig). Read-only integrity check of the ledger. */
@RestController
@RequestMapping("/api/admin/reconciliation")
@Tag(name = "Admin", description = "Admin-only: deposits, reconciliation and the audit log")
public class ReconciliationController {

    private final LedgerEntryRepository ledger;

    public ReconciliationController(LedgerEntryRepository ledger) {
        this.ledger = ledger;
    }

    @Operation(summary = "Check every cached balance against the ledger entries")
    @GetMapping
    @Transactional(readOnly = true)
    public ReconciliationReport reconcile() {
        var mismatches = ledger.findBalanceMismatches();
        var unbalanced = ledger.findUnbalancedTransferIds();
        return new ReconciliationReport(mismatches.isEmpty() && unbalanced.isEmpty(), mismatches, unbalanced);
    }
}
