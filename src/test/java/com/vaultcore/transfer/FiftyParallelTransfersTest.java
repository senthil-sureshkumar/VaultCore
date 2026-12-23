package com.vaultcore.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vaultcore.ledger.LedgerEntryRepository;
import com.vaultcore.support.AbstractIntegrationTest;
import com.vaultcore.support.ConcurrentRunner;
import com.vaultcore.support.TestApi;
import com.vaultcore.support.TestApi.FundedAccount;
import com.vaultcore.support.TestApi.Session;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The headline concurrency proof: 50 transfers released at the same instant against a real Postgres.
 * Each test checks a different promise the ledger makes under load.
 */
class FiftyParallelTransfersTest extends AbstractIntegrationTest {

    private static final int PARALLEL = 50;

    @Autowired
    private TestApi api;
    @Autowired
    private LedgerEntryRepository ledger;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper mapper;

    private Session admin;

    @BeforeEach
    void setUp() {
        admin = api.createAdmin();
    }

    private static long count(List<ResponseEntity<String>> responses, HttpStatus status) {
        return responses.stream().filter(r -> r.getStatusCode() == status).count();
    }

    /**
     * Asks the admin reconciliation endpoint, then checks that none of THIS test's accounts or transfers are
     * flagged. (We cannot demand "healthy": true for the whole database, because other test classes deliberately
     * corrupt a balance in the same shared Postgres to prove reconciliation can detect it.)
     */
    private void assertMyBooksBalance(List<FundedAccount> accounts) throws Exception {
        ResponseEntity<String> response = api.call(HttpMethod.GET, "/api/admin/reconciliation", admin.accessToken(),
                null, String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode report = mapper.readTree(response.getBody());

        Set<String> flaggedAccounts = new HashSet<>();
        report.get("balanceMismatches").forEach(m -> flaggedAccounts.add(m.get("accountId").asText()));
        Set<String> flaggedTransfers = new HashSet<>();
        report.get("unbalancedTransfers").forEach(t -> flaggedTransfers.add(t.asText()));

        List<String> myAccountIds = accounts.stream().map(a -> a.id().toString()).toList();
        String placeholders = String.join(",", java.util.Collections.nCopies(accounts.size(), "?"));
        List<String> myTransferIds = jdbc.queryForList(
                "SELECT id::text FROM transfers WHERE from_account_id::text IN (" + placeholders + ")",
                String.class, myAccountIds.toArray());

        assertThat(myTransferIds).as("this test created transfers").isNotEmpty();
        assertThat(flaggedAccounts).as("accounts whose cached balance differs from the ledger")
                .doesNotContainAnyElementsOf(myAccountIds);
        assertThat(flaggedTransfers).as("transfers whose debits and credits differ")
                .doesNotContainAnyElementsOf(myTransferIds);
    }

    /**
     * Five accounts send to each other in every direction at once (A to B while B to A, around a ring).
     * This is the deadlock trap: any two transfers that lock the same pair in opposite order would freeze.
     * We predict every balance from the request list, so a lost or doubled update cannot hide.
     */
    @Test
    void fiftyTransfersCrissCrossingFiveAccounts_noDeadlock_everyBalanceExact() throws Exception {
        long start = 100_000;
        List<FundedAccount> accounts = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            accounts.add(api.fundedAccount(admin, "INR", start));
        }
        long[] expected = new long[5];
        Arrays.fill(expected, start);

        List<Callable<ResponseEntity<String>>> tasks = new ArrayList<>();
        for (int i = 0; i < PARALLEL; i++) {
            int from = i % 5;
            int to = (from + 1 + (i / 5) % 4) % 5;       // always a different account
            long amount = 100 + i * 10L;
            expected[from] -= amount;
            expected[to] += amount;
            String key = "web-" + UUID.randomUUID();
            FundedAccount source = accounts.get(from);
            FundedAccount target = accounts.get(to);
            tasks.add(() -> api.transfer(source.owner(), key, source.id(), target.id(), amount));
        }

        List<ResponseEntity<String>> responses = ConcurrentRunner.runAtOnce(tasks);

        assertThat(responses).noneMatch(r -> r.getStatusCode().is5xxServerError());
        assertThat(count(responses, HttpStatus.CREATED)).isEqualTo(PARALLEL);
        long total = 0;
        for (int i = 0; i < 5; i++) {
            FundedAccount a = accounts.get(i);
            long cached = api.balanceOf(a.owner(), a.id());
            assertThat(cached).as("cached balance of account %d", i).isEqualTo(expected[i]).isGreaterThanOrEqualTo(0);
            assertThat(ledger.derivedBalance(a.id())).as("ledger balance of account %d", i).isEqualTo(expected[i]);
            total += cached;
        }
        assertThat(total).as("money is neither created nor destroyed").isEqualTo(5 * start);
        assertMyBooksBalance(accounts);
    }

    /**
     * 50 people try to spend from one account that can afford exactly 33 of them (33 x 300 = 9,900 of 10,000).
     * Not "about 33": exactly 33 succeed, 17 are refused, and 100 is left.
     */
    @Test
    void fiftyParallelSpendsFromOneAccount_exactlyAsManySucceedAsTheBalanceAllows() throws Exception {
        FundedAccount alice = api.fundedAccount(admin, "INR", 10_000);
        FundedAccount bob = api.fundedAccount(admin, "INR", 0);
        List<Callable<ResponseEntity<String>>> tasks = new ArrayList<>();
        for (int i = 0; i < PARALLEL; i++) {
            String key = "spend-" + UUID.randomUUID();
            tasks.add(() -> api.transfer(alice.owner(), key, alice.id(), bob.id(), 300));
        }

        List<ResponseEntity<String>> responses = ConcurrentRunner.runAtOnce(tasks);

        assertThat(responses).noneMatch(r -> r.getStatusCode().is5xxServerError());
        assertThat(count(responses, HttpStatus.CREATED)).isEqualTo(33);
        assertThat(count(responses, HttpStatus.UNPROCESSABLE_ENTITY)).isEqualTo(17);
        assertThat(api.balanceOf(alice.owner(), alice.id())).isEqualTo(100);
        assertThat(api.balanceOf(bob.owner(), bob.id())).isEqualTo(9_900);
        assertThat(ledger.derivedBalance(alice.id())).isEqualTo(100);
        assertThat(ledger.derivedBalance(bob.id())).isEqualTo(9_900);
        Integer entries = jdbc.queryForObject(
                "SELECT count(*) FROM ledger_entries WHERE account_id IN (?, ?) AND transfer_id IN "
                        + "(SELECT id FROM transfers WHERE initiated_by = ?)",
                Integer.class, alice.id(), bob.id(), alice.owner().userId());
        assertThat(entries).as("two ledger entries per successful transfer, none for refused ones").isEqualTo(66);
        assertMyBooksBalance(List.of(alice, bob));
    }

    /**
     * A flaky network makes clients send every request twice. 25 real transfers, each submitted twice with the
     * same Idempotency-Key, all 50 at once: still exactly 25 transfers and 25,000 moved.
     */
    @Test
    void fiftyRequestsThatAreTwentyFiveRetriedPairs_moveMoneyExactlyTwentyFiveTimes() throws Exception {
        FundedAccount alice = api.fundedAccount(admin, "INR", 100_000);
        FundedAccount bob = api.fundedAccount(admin, "INR", 0);
        List<Callable<ResponseEntity<String>>> tasks = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            String key = "pair-" + UUID.randomUUID();
            keys.add(key);
            for (int attempt = 0; attempt < 2; attempt++) {
                tasks.add(() -> api.transfer(alice.owner(), key, alice.id(), bob.id(), 1_000));
            }
        }

        List<ResponseEntity<String>> responses = ConcurrentRunner.runAtOnce(tasks);

        assertThat(responses).noneMatch(r -> r.getStatusCode().is5xxServerError());
        assertThat(count(responses, HttpStatus.CREATED)).isEqualTo(25);
        assertThat(responses).allMatch(r -> r.getStatusCode() == HttpStatus.CREATED
                || r.getStatusCode() == HttpStatus.OK || r.getStatusCode() == HttpStatus.CONFLICT);
        for (String key : keys) {
            Integer rows = jdbc.queryForObject(
                    "SELECT count(*) FROM transfers WHERE initiated_by = ? AND idempotency_key = ?",
                    Integer.class, alice.owner().userId(), key);
            assertThat(rows).as(key).isEqualTo(1);
        }
        assertThat(api.balanceOf(alice.owner(), alice.id())).isEqualTo(75_000);
        assertThat(api.balanceOf(bob.owner(), bob.id())).isEqualTo(25_000);
        assertThat(ledger.derivedBalance(alice.id())).isEqualTo(75_000);
        assertMyBooksBalance(List.of(alice, bob));
    }
}
