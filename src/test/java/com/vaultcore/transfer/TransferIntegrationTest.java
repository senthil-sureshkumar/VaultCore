package com.vaultcore.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import com.vaultcore.account.dto.AccountResponse;
import com.vaultcore.ledger.Direction;
import com.vaultcore.ledger.LedgerEntry;
import com.vaultcore.ledger.LedgerEntryRepository;
import com.vaultcore.support.AbstractIntegrationTest;
import com.vaultcore.support.TestApi;
import com.vaultcore.support.TestApi.FundedAccount;
import com.vaultcore.support.TestApi.Session;
import com.vaultcore.transfer.dto.TransferResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

/** The behaviour contract for POST /api/transfers. Spec: docs/phase4-transfer-spec.md */
class TransferIntegrationTest extends AbstractIntegrationTest {

    private static final String SYSTEM_INR = "00000000-0000-0000-0000-000000000001";

    @Autowired
    private TestApi api;
    @Autowired
    private LedgerEntryRepository ledger;
    @Autowired
    private JdbcTemplate jdbc;

    private Session admin;
    private FundedAccount alice;   // 100_000 INR minor units
    private FundedAccount bob;     // 0

    @BeforeEach
    void setUp() {
        admin = api.createAdmin();
        alice = api.fundedAccount(admin, "INR", 100_000);
        bob = api.fundedAccount(admin, "INR", 0);
    }

    private static String key() {
        return "key-" + UUID.randomUUID();
    }

    private int transferRows(Session user, String key) {
        return jdbc.queryForObject("SELECT count(*) FROM transfers WHERE initiated_by = ? AND idempotency_key = ?",
                Integer.class, user.userId(), key);
    }

    // ---------- happy path ----------

    @Test
    void movesMoneyAndReturns201() {
        ResponseEntity<String> response = api.transfer(alice.owner(), key(), alice.id(), bob.id(), 30_000);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        TransferResponse transfer = api.parseTransfer(response);
        assertThat(transfer.amountMinor()).isEqualTo(30_000);
        assertThat(transfer.currency()).isEqualTo("INR");
        assertThat(transfer.status()).isEqualTo(TransferStatus.COMPLETED);
        assertThat(transfer.fromAccountId()).isEqualTo(alice.id());
        assertThat(transfer.toAccountId()).isEqualTo(bob.id());
        assertThat(api.balanceOf(alice.owner(), alice.id())).isEqualTo(70_000);
        assertThat(api.balanceOf(bob.owner(), bob.id())).isEqualTo(30_000);
    }

    @Test
    void writesOneDebitAndOneCreditWithSameAmount() {
        TransferResponse transfer = api.parseTransfer(
                api.transfer(alice.owner(), key(), alice.id(), bob.id(), 12_345));

        List<LedgerEntry> entries = ledger.findByTransferId(transfer.id());

        assertThat(entries).hasSize(2);
        assertThat(entries).filteredOn(e -> e.getDirection() == Direction.DEBIT)
                .singleElement().satisfies(e -> {
                    assertThat(e.getAccountId()).isEqualTo(alice.id());
                    assertThat(e.getAmount()).isEqualTo(12_345);
                });
        assertThat(entries).filteredOn(e -> e.getDirection() == Direction.CREDIT)
                .singleElement().satisfies(e -> {
                    assertThat(e.getAccountId()).isEqualTo(bob.id());
                    assertThat(e.getAmount()).isEqualTo(12_345);
                });
    }

    @Test
    void cachedBalancesStayEqualToLedgerSums() {
        api.transfer(alice.owner(), key(), alice.id(), bob.id(), 5_000);
        api.transfer(alice.owner(), key(), alice.id(), bob.id(), 7_000);

        assertThat(ledger.derivedBalance(alice.id())).isEqualTo(88_000);
        assertThat(ledger.derivedBalance(bob.id())).isEqualTo(12_000);
        assertThat(api.balanceOf(alice.owner(), alice.id())).isEqualTo(88_000);
        assertThat(api.balanceOf(bob.owner(), bob.id())).isEqualTo(12_000);
    }

    @Test
    void canSpendTheEntireBalanceDownToExactlyZero() {
        ResponseEntity<String> response = api.transfer(alice.owner(), key(), alice.id(), bob.id(), 100_000);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(api.balanceOf(alice.owner(), alice.id())).isZero();
    }

    // ---------- input validation (already enforced by the controller) ----------

    @Test
    void missingIdempotencyKeyIs400() {
        assertThat(api.transfer(alice.owner(), null, alice.id(), bob.id(), 100).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void blankOrOverlongIdempotencyKeyIs400() {
        assertThat(api.transfer(alice.owner(), "  ", alice.id(), bob.id(), 100).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(api.transfer(alice.owner(), "k".repeat(101), alice.id(), bob.id(), 100).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void zeroNegativeAndHugeAmountsAre400() {
        for (long bad : new long[]{0, -1, Long.MAX_VALUE}) {
            assertThat(api.transfer(alice.owner(), key(), alice.id(), bob.id(), bad).getStatusCode())
                    .as("amount %d", bad).isEqualTo(HttpStatus.BAD_REQUEST);
        }
    }

    @Test
    void missingFieldsAre400() {
        ResponseEntity<String> response = api.transferRaw(alice.owner(), key(), Map.of("amountMinor", 100));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void requiresLogin() {
        assertThat(api.transfer(null, key(), alice.id(), bob.id(), 100).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    // ---------- ownership and account rules ----------

    @Test
    void cannotSpendFromSomeoneElsesAccount() {
        // bob tries to pull money out of alice's account
        ResponseEntity<String> response = api.transfer(bob.owner(), key(), alice.id(), bob.id(), 1_000);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(api.balanceOf(alice.owner(), alice.id())).isEqualTo(100_000);
        assertThat(api.balanceOf(bob.owner(), bob.id())).isZero();
    }

    @Test
    void cannotSpendFromASystemAccount() {
        ResponseEntity<String> response = api.transfer(alice.owner(), key(), UUID.fromString(SYSTEM_INR),
                alice.id(), 1_000);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void unknownDestinationIs404() {
        ResponseEntity<String> response = api.transfer(alice.owner(), key(), alice.id(), UUID.randomUUID(), 1_000);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(api.balanceOf(alice.owner(), alice.id())).isEqualTo(100_000);
    }

    @Test
    void cannotSendToASystemAccount() {
        ResponseEntity<String> response = api.transfer(alice.owner(), key(), alice.id(),
                UUID.fromString(SYSTEM_INR), 1_000);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(api.balanceOf(alice.owner(), alice.id())).isEqualTo(100_000);
    }

    @Test
    void cannotSendToTheSameAccount() {
        ResponseEntity<String> response = api.transfer(alice.owner(), key(), alice.id(), alice.id(), 1_000);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(api.balanceOf(alice.owner(), alice.id())).isEqualTo(100_000);
    }

    @Test
    void currencyMismatchIs422() {
        AccountResponse bobUsd = api.openAccount(bob.owner(), "USD");

        ResponseEntity<String> response = api.transfer(alice.owner(), key(), alice.id(), bobUsd.id(), 1_000);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(api.balanceOf(alice.owner(), alice.id())).isEqualTo(100_000);
    }

    @Test
    void frozenSourceIs422() {
        jdbc.update("UPDATE accounts SET status = 'FROZEN' WHERE id = ?", alice.id());

        ResponseEntity<String> response = api.transfer(alice.owner(), key(), alice.id(), bob.id(), 1_000);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void frozenDestinationIs422() {
        jdbc.update("UPDATE accounts SET status = 'FROZEN' WHERE id = ?", bob.id());

        ResponseEntity<String> response = api.transfer(alice.owner(), key(), alice.id(), bob.id(), 1_000);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(api.balanceOf(alice.owner(), alice.id())).isEqualTo(100_000);
    }

    @Test
    void insufficientFundsIs422AndChangesNothing() {
        String key = key();

        ResponseEntity<String> response = api.transfer(alice.owner(), key, alice.id(), bob.id(), 100_001);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(api.balanceOf(alice.owner(), alice.id())).isEqualTo(100_000);
        assertThat(api.balanceOf(bob.owner(), bob.id())).isZero();
        assertThat(transferRows(alice.owner(), key)).isZero();
        assertThat(ledger.derivedBalance(alice.id())).isEqualTo(100_000);
    }

    // ---------- idempotency ----------

    @Test
    void replayingTheSameRequestReturnsTheOriginalAndMovesMoneyOnce() {
        String key = key();
        ResponseEntity<String> first = api.transfer(alice.owner(), key, alice.id(), bob.id(), 30_000);

        ResponseEntity<String> replay = api.transfer(alice.owner(), key, alice.id(), bob.id(), 30_000);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(api.parseTransfer(replay).id()).isEqualTo(api.parseTransfer(first).id());
        assertThat(api.balanceOf(alice.owner(), alice.id())).isEqualTo(70_000);
        assertThat(api.balanceOf(bob.owner(), bob.id())).isEqualTo(30_000);
        assertThat(transferRows(alice.owner(), key)).isEqualTo(1);
        assertThat(ledger.findByTransferId(api.parseTransfer(first).id())).hasSize(2);
    }

    @Test
    void replayIsStillAnsweredEvenIfTheAccountIsFrozenLater() {
        String key = key();
        TransferResponse original = api.parseTransfer(
                api.transfer(alice.owner(), key, alice.id(), bob.id(), 1_000));
        jdbc.update("UPDATE accounts SET status = 'FROZEN' WHERE id = ?", alice.id());

        ResponseEntity<String> replay = api.transfer(alice.owner(), key, alice.id(), bob.id(), 1_000);

        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(api.parseTransfer(replay).id()).isEqualTo(original.id());
    }

    @Test
    void sameKeyWithDifferentAmountIs422AndMovesNothingMore() {
        String key = key();
        api.transfer(alice.owner(), key, alice.id(), bob.id(), 30_000);

        ResponseEntity<String> conflicting = api.transfer(alice.owner(), key, alice.id(), bob.id(), 40_000);

        assertThat(conflicting.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(api.balanceOf(alice.owner(), alice.id())).isEqualTo(70_000);
    }

    @Test
    void sameKeyWithDifferentDestinationIs422() {
        FundedAccount carol = api.fundedAccount(admin, "INR", 0);
        String key = key();
        api.transfer(alice.owner(), key, alice.id(), bob.id(), 30_000);

        ResponseEntity<String> conflicting = api.transfer(alice.owner(), key, alice.id(), carol.id(), 30_000);

        assertThat(conflicting.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(api.balanceOf(carol.owner(), carol.id())).isZero();
    }

    @Test
    void twoUsersCanUseTheSameKeyStringIndependently() {
        FundedAccount carol = api.fundedAccount(admin, "INR", 50_000);
        String shared = "shared-key-" + UUID.randomUUID();

        ResponseEntity<String> fromAlice = api.transfer(alice.owner(), shared, alice.id(), bob.id(), 1_000);
        ResponseEntity<String> fromCarol = api.transfer(carol.owner(), shared, carol.id(), bob.id(), 2_000);

        assertThat(fromAlice.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(fromCarol.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(api.balanceOf(bob.owner(), bob.id())).isEqualTo(3_000);
    }

    @Test
    void aRejectedAttemptDoesNotConsumeTheKey() {
        FundedAccount poor = api.fundedAccount(admin, "INR", 100);
        String key = key();
        assertThat(api.transfer(poor.owner(), key, poor.id(), bob.id(), 500).getStatusCode())
                .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        api.deposit(admin, poor.id(), 1_000);
        ResponseEntity<String> retry = api.transfer(poor.owner(), key, poor.id(), bob.id(), 500);

        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(api.balanceOf(poor.owner(), poor.id())).isEqualTo(600);
    }
}
