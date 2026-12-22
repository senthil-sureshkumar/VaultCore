package com.vaultcore.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import com.vaultcore.ledger.LedgerEntryRepository;
import com.vaultcore.support.AbstractIntegrationTest;
import com.vaultcore.support.ConcurrentRunner;
import com.vaultcore.support.TestApi;
import com.vaultcore.support.TestApi.FundedAccount;
import com.vaultcore.support.TestApi.Session;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Races on purpose: every task is released at the same instant against a real Postgres.
 * These are the tests that prove double-spend, double-processing and deadlocks cannot happen.
 */
class TransferConcurrencyTest extends AbstractIntegrationTest {

    @Autowired
    private TestApi api;
    @Autowired
    private LedgerEntryRepository ledger;
    @Autowired
    private JdbcTemplate jdbc;

    private Session admin;

    @BeforeEach
    void setUp() {
        admin = api.createAdmin();
    }

    private static long count(List<ResponseEntity<String>> responses, HttpStatus status) {
        return responses.stream().filter(r -> r.getStatusCode() == status).count();
    }

    private static void assertNoServerErrors(List<ResponseEntity<String>> responses) {
        assertThat(responses).noneMatch(r -> r.getStatusCode().is5xxServerError());
    }

    @Test
    void doubleSpend_tenParallelTransfersOfTheWholeBalance_onlyOneSucceeds() throws Exception {
        FundedAccount alice = api.fundedAccount(admin, "INR", 10_000);
        FundedAccount bob = api.fundedAccount(admin, "INR", 0);
        List<Callable<ResponseEntity<String>>> tasks = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            String key = "spend-" + UUID.randomUUID();
            tasks.add(() -> api.transfer(alice.owner(), key, alice.id(), bob.id(), 10_000));
        }

        List<ResponseEntity<String>> responses = ConcurrentRunner.runAtOnce(tasks);

        assertNoServerErrors(responses);
        assertThat(count(responses, HttpStatus.CREATED)).isEqualTo(1);
        assertThat(count(responses, HttpStatus.UNPROCESSABLE_ENTITY)).isEqualTo(9);
        assertThat(api.balanceOf(alice.owner(), alice.id())).isZero();
        assertThat(api.balanceOf(bob.owner(), bob.id())).isEqualTo(10_000);
        assertThat(ledger.derivedBalance(alice.id())).isZero();
        assertThat(ledger.derivedBalance(bob.id())).isEqualTo(10_000);
    }

    @Test
    void oppositeDirectionTransfersAtTheSameTime_noDeadlock_moneyConserved() throws Exception {
        FundedAccount alice = api.fundedAccount(admin, "INR", 100_000);
        FundedAccount bob = api.fundedAccount(admin, "INR", 100_000);
        List<Callable<ResponseEntity<String>>> tasks = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            String k1 = "a2b-" + UUID.randomUUID();
            String k2 = "b2a-" + UUID.randomUUID();
            tasks.add(() -> api.transfer(alice.owner(), k1, alice.id(), bob.id(), 100));
            tasks.add(() -> api.transfer(bob.owner(), k2, bob.id(), alice.id(), 100));
        }

        List<ResponseEntity<String>> responses = ConcurrentRunner.runAtOnce(tasks);

        assertNoServerErrors(responses);
        assertThat(count(responses, HttpStatus.CREATED)).isEqualTo(40);
        assertThat(api.balanceOf(alice.owner(), alice.id())).isEqualTo(100_000);
        assertThat(api.balanceOf(bob.owner(), bob.id())).isEqualTo(100_000);
        assertThat(ledger.derivedBalance(alice.id())).isEqualTo(100_000);
        assertThat(ledger.derivedBalance(bob.id())).isEqualTo(100_000);
    }

    @Test
    void tenIdenticalRequestsWithTheSameKey_moveMoneyExactlyOnce() throws Exception {
        FundedAccount alice = api.fundedAccount(admin, "INR", 10_000);
        FundedAccount bob = api.fundedAccount(admin, "INR", 0);
        String key = "dup-" + UUID.randomUUID();
        List<Callable<ResponseEntity<String>>> tasks = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tasks.add(() -> api.transfer(alice.owner(), key, alice.id(), bob.id(), 1_000));
        }

        List<ResponseEntity<String>> responses = ConcurrentRunner.runAtOnce(tasks);

        assertNoServerErrors(responses);
        assertThat(count(responses, HttpStatus.CREATED)).isEqualTo(1);
        assertThat(responses).allMatch(r -> r.getStatusCode() == HttpStatus.CREATED
                || r.getStatusCode() == HttpStatus.OK || r.getStatusCode() == HttpStatus.CONFLICT);
        Integer rows = jdbc.queryForObject(
                "SELECT count(*) FROM transfers WHERE initiated_by = ? AND idempotency_key = ?",
                Integer.class, alice.owner().userId(), key);
        assertThat(rows).isEqualTo(1);
        assertThat(api.balanceOf(alice.owner(), alice.id())).isEqualTo(9_000);
        assertThat(api.balanceOf(bob.owner(), bob.id())).isEqualTo(1_000);
        assertThat(ledger.derivedBalance(alice.id())).isEqualTo(9_000);
    }

    @Test
    void thirtyParallelTransfersToDifferentRecipients_allSucceed_totalIsConserved() throws Exception {
        FundedAccount alice = api.fundedAccount(admin, "INR", 100_000);
        List<FundedAccount> recipients = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            recipients.add(api.fundedAccount(admin, "INR", 0));
        }
        List<Callable<ResponseEntity<String>>> tasks = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            FundedAccount target = recipients.get(i % 3);
            String key = "fan-" + UUID.randomUUID();
            tasks.add(() -> api.transfer(alice.owner(), key, alice.id(), target.id(), 1_000));
        }

        List<ResponseEntity<String>> responses = ConcurrentRunner.runAtOnce(tasks);

        assertNoServerErrors(responses);
        assertThat(count(responses, HttpStatus.CREATED)).isEqualTo(30);
        assertThat(api.balanceOf(alice.owner(), alice.id())).isEqualTo(70_000);
        long received = recipients.stream().mapToLong(r -> api.balanceOf(r.owner(), r.id())).sum();
        assertThat(received).isEqualTo(30_000);
        assertThat(ledger.derivedBalance(alice.id())).isEqualTo(70_000);
    }
}
