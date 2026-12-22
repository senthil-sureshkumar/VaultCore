package com.vaultcore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vaultcore.support.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/** Proves the database enforces our money rules by itself, independent of Java code. */
class SchemaConstraintsTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    private UUID newUser() {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, password_hash, role) VALUES (?, ?, 'x', 'CUSTOMER')",
                id, id + "@test.com");
        return id;
    }

    private UUID newAccount(UUID owner, long balance) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO accounts (id, owner_id, account_number, currency, cached_balance) "
                + "VALUES (?, ?, ?, 'INR', ?)", id, owner, "T" + id.toString().replace("-", ""), balance);
        return id;
    }

    private UUID newTransfer(UUID user, UUID from, UUID to, String key) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO transfers (id, idempotency_key, initiated_by, request_hash, "
                + "from_account_id, to_account_id, amount, currency, status) "
                + "VALUES (?, ?, ?, 'h', ?, ?, 100, 'INR', 'COMPLETED')", id, key, user, from, to);
        return id;
    }

    @Test
    void oneSystemAccountIsSeededPerSupportedCurrency() {
        var currencies = jdbc.queryForList(
                "SELECT currency FROM accounts WHERE is_system ORDER BY currency", String.class);
        assertThat(currencies).containsExactly("EUR", "INR", "USD");
    }

    @Test
    void customerAccountCannotHaveNegativeBalance() {
        UUID user = newUser();
        assertThatThrownBy(() -> newAccount(user, -1)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void sameIdempotencyKeyCannotBeUsedTwiceByOneUser() {
        UUID user = newUser();
        UUID a = newAccount(user, 1000);
        UUID b = newAccount(user, 0);
        newTransfer(user, a, b, "key-1");

        assertThatThrownBy(() -> newTransfer(user, a, b, "key-1")).isInstanceOf(DataAccessException.class);
    }

    @Test
    void transferToSameAccountIsRejected() {
        UUID user = newUser();
        UUID a = newAccount(user, 1000);
        assertThatThrownBy(() -> newTransfer(user, a, a, "key-2")).isInstanceOf(DataAccessException.class);
    }

    @Test
    void ledgerEntriesCannotBeUpdatedOrDeleted() {
        UUID user = newUser();
        UUID a = newAccount(user, 1000);
        UUID b = newAccount(user, 0);
        UUID transfer = newTransfer(user, a, b, "key-3");
        jdbc.update("INSERT INTO ledger_entries (transfer_id, account_id, direction, amount, currency) "
                + "VALUES (?, ?, 'DEBIT', 100, 'INR')", transfer, a);

        assertThatThrownBy(() -> jdbc.update("UPDATE ledger_entries SET amount = 1"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM ledger_entries"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
    }

    @Test
    void auditLogCannotBeUpdatedOrDeleted() {
        jdbc.update("INSERT INTO audit_log (action) VALUES ('TEST')");

        assertThatThrownBy(() -> jdbc.update("UPDATE audit_log SET action = 'X'"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM audit_log"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
    }
}
