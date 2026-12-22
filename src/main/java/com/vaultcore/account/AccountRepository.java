package com.vaultcore.account;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    List<Account> findByOwnerIdOrderByCreatedAtAsc(UUID ownerId);

    /** The ownership check lives in the query: someone else's account is simply "not found". */
    Optional<Account> findByIdAndOwnerId(UUID id, UUID ownerId);

    Optional<Account> findBySystemTrueAndCurrency(String currency);

    boolean existsByAccountNumber(String accountNumber);

    /**
     * Adds (or subtracts, if negative) from the cached balance in ONE SQL statement:
     * "balance = balance + delta" is atomic in the database, so concurrent calls cannot overwrite each other.
     * Clears the persistence context so the next findById sees the new value.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Account a set a.cachedBalance = a.cachedBalance + :delta where a.id = :id")
    int addToBalance(@Param("id") UUID id, @Param("delta") long delta);
}
