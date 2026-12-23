package com.vaultcore.ledger;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    List<LedgerEntry> findByTransferId(UUID transferId);

    /**
     * Statement for one account, newest first. Every transfer has exactly two entries, so joining the
     * "other" entry of the same transfer gives the counterparty. The ORDER BY matches the index
     * idx_ledger_account_history (account_id, created_at DESC, id DESC); id breaks ties so pages never
     * overlap or skip rows.
     */
    @Query(value = """
            select new com.vaultcore.ledger.TransactionView(e.id, e.transferId, e.direction, e.amount,
                   e.currency, c.accountNumber, e.createdAt)
            from LedgerEntry e
            join LedgerEntry o on o.transferId = e.transferId and o.accountId <> e.accountId
            join Account c on c.id = o.accountId
            where e.accountId = :accountId
            order by e.createdAt desc, e.id desc
            """,
            countQuery = "select count(e) from LedgerEntry e where e.accountId = :accountId")
    Page<TransactionView> findHistory(@Param("accountId") UUID accountId, Pageable pageable);

    /** The true balance of an account: credits minus debits. */
    @Query("""
            select coalesce(sum(case when e.direction = com.vaultcore.ledger.Direction.CREDIT
                                     then e.amount else -e.amount end), 0L)
            from LedgerEntry e where e.accountId = :accountId
            """)
    long derivedBalance(@Param("accountId") UUID accountId);

    /** Accounts whose cached balance does not equal credits minus debits. Should always be empty. */
    @Query("""
            select new com.vaultcore.ledger.BalanceMismatch(a.id, a.cachedBalance,
                   coalesce(sum(case when e.direction = com.vaultcore.ledger.Direction.CREDIT
                                     then e.amount else -e.amount end), 0L))
            from Account a left join LedgerEntry e on e.accountId = a.id
            group by a.id, a.cachedBalance
            having a.cachedBalance <> coalesce(sum(case when e.direction = com.vaultcore.ledger.Direction.CREDIT
                                                        then e.amount else -e.amount end), 0L)
            """)
    List<BalanceMismatch> findBalanceMismatches();

    /** Transfers whose debits and credits do not cancel out. Double-entry means this must be empty. */
    @Query("""
            select e.transferId from LedgerEntry e
            group by e.transferId
            having sum(case when e.direction = com.vaultcore.ledger.Direction.CREDIT
                            then e.amount else -e.amount end) <> 0
            """)
    List<UUID> findUnbalancedTransferIds();
}
