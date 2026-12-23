package com.vaultcore.account;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    List<Account> findByOwnerIdOrderByCreatedAtAsc(UUID ownerId);

    /** The ownership check lives in the query: someone else's account is simply "not found". */
    Optional<Account> findByIdAndOwnerId(UUID id, UUID ownerId);

    /**
     * Ownership check that does NOT load the Account entity. That matters for transfers: an entity
     * loaded before the row lock stays cached by Hibernate with its OLD balance, and the later
     * SELECT ... FOR UPDATE would hand back that stale copy instead of the fresh row.
     */
    boolean existsByIdAndOwnerId(UUID id, UUID ownerId);

    Optional<Account> findBySystemTrueAndCurrency(String currency);

    /**
     * SELECT ... FOR UPDATE: locks this row until the surrounding transaction ends. Anyone else who
     * asks for the same lock waits here, then sees the up-to-date balance. Only works inside a
     * transaction: outside one, the lock would be released immediately.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.id = :id")
    Optional<Account> findByIdForUpdate(@Param("id") UUID id);

    boolean existsByAccountNumber(String accountNumber);

    Optional<Account> findByAccountNumber(String accountNumber);

    /**
     * Adds (or subtracts, if negative) from the cached balance in ONE SQL statement:
     * "balance = balance + delta" is atomic in the database, so concurrent calls cannot overwrite each other.
     * Clears the persistence context so the next findById sees the new value.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Account a set a.cachedBalance = a.cachedBalance + :delta where a.id = :id")
    int addToBalance(@Param("id") UUID id, @Param("delta") long delta);
}
