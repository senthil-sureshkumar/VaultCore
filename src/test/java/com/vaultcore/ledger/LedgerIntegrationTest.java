package com.vaultcore.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vaultcore.account.dto.AccountResponse;
import com.vaultcore.common.exception.ApiError;
import com.vaultcore.support.AbstractIntegrationTest;
import com.vaultcore.support.TestApi;
import com.vaultcore.support.TestApi.Session;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

class LedgerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestApi api;
    @Autowired
    private LedgerEntryRepository ledger;
    @Autowired
    private JdbcTemplate jdbc;

    private ResponseEntity<ApiError> depositRaw(Session who, UUID accountId, Object body) {
        return api.call(HttpMethod.POST, "/api/admin/accounts/" + accountId + "/deposit", who.accessToken(),
                body, ApiError.class);
    }

    private ReconciliationReport reconcile(Session admin) {
        return api.call(HttpMethod.GET, "/api/admin/reconciliation", admin.accessToken(), null,
                ReconciliationReport.class).getBody();
    }

    @Test
    void depositWritesBalancedDoubleEntryAndUpdatesBalance() {
        Session admin = api.createAdmin();
        AccountResponse account = api.openAccount(api.registerCustomer(), "INR");

        DepositResponse result = api.deposit(admin, account.id(), 50_000);

        assertThat(result.balanceMinor()).isEqualTo(50_000);
        List<LedgerEntry> entries = ledger.findByTransferId(result.transferId());
        assertThat(entries).hasSize(2);
        assertThat(entries).extracting(LedgerEntry::getDirection)
                .containsExactlyInAnyOrder(Direction.DEBIT, Direction.CREDIT);
        assertThat(entries).extracting(LedgerEntry::getAmount).containsOnly(50_000L);
        assertThat(ledger.derivedBalance(account.id())).isEqualTo(50_000);
    }

    @Test
    void severalDepositsAccumulate() {
        Session admin = api.createAdmin();
        AccountResponse account = api.openAccount(api.registerCustomer(), "USD");

        api.deposit(admin, account.id(), 1_000);
        DepositResponse second = api.deposit(admin, account.id(), 2_500);

        assertThat(second.balanceMinor()).isEqualTo(3_500);
        assertThat(ledger.derivedBalance(account.id())).isEqualTo(3_500);
    }

    @Test
    void customerSeesDepositedBalanceOnTheirAccount() {
        Session admin = api.createAdmin();
        Session alice = api.registerCustomer();
        AccountResponse account = api.openAccount(alice, "EUR");
        api.deposit(admin, account.id(), 1_234);

        AccountResponse reread = api.call(HttpMethod.GET, "/api/accounts/" + account.id(), alice.accessToken(),
                null, AccountResponse.class).getBody();

        assertThat(reread.balanceMinor()).isEqualTo(1_234);
    }

    @Test
    void customerCannotDeposit() {
        Session alice = api.registerCustomer();
        AccountResponse account = api.openAccount(alice, "INR");

        ResponseEntity<ApiError> response = depositRaw(alice, account.id(), new DepositRequest(100));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void depositRejectsZeroNegativeAndHugeAmounts() {
        Session admin = api.createAdmin();
        AccountResponse account = api.openAccount(api.registerCustomer(), "INR");

        assertThat(depositRaw(admin, account.id(), new DepositRequest(0)).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(depositRaw(admin, account.id(), new DepositRequest(-5)).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(depositRaw(admin, account.id(), new DepositRequest(Long.MAX_VALUE)).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void depositToUnknownAccountIs404() {
        Session admin = api.createAdmin();

        assertThat(depositRaw(admin, UUID.randomUUID(), new DepositRequest(100)).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void depositIntoSystemAccountIsRejected() {
        Session admin = api.createAdmin();

        ResponseEntity<ApiError> response = depositRaw(admin,
                UUID.fromString("00000000-0000-0000-0000-000000000001"), new DepositRequest(100));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void depositIntoFrozenAccountIsRejectedAndChangesNothing() {
        Session admin = api.createAdmin();
        AccountResponse account = api.openAccount(api.registerCustomer(), "INR");
        jdbc.update("UPDATE accounts SET status = 'FROZEN' WHERE id = ?", account.id());

        ResponseEntity<ApiError> response = depositRaw(admin, account.id(), new DepositRequest(100));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(ledger.derivedBalance(account.id())).isZero();
    }

    @Test
    void reconciliationShowsDepositedAccountAsHealthy() {
        Session admin = api.createAdmin();
        AccountResponse account = api.openAccount(api.registerCustomer(), "INR");
        DepositResponse deposit = api.deposit(admin, account.id(), 777);

        ReconciliationReport report = reconcile(admin);

        // Other tests share this database and plant bad data on purpose, so check OUR rows only.
        assertThat(report.balanceMismatches()).extracting(BalanceMismatch::accountId)
                .doesNotContain(account.id());
        assertThat(report.unbalancedTransfers()).doesNotContain(deposit.transferId());
    }

    @Test
    void reconciliationDetectsATamperedCachedBalance() {
        Session admin = api.createAdmin();
        AccountResponse account = api.openAccount(api.registerCustomer(), "INR");
        api.deposit(admin, account.id(), 1_000);
        jdbc.update("UPDATE accounts SET cached_balance = 999999 WHERE id = ?", account.id());

        ReconciliationReport report = reconcile(admin);

        assertThat(report.healthy()).isFalse();
        assertThat(report.balanceMismatches())
                .filteredOn(m -> m.accountId().equals(account.id()))
                .singleElement()
                .satisfies(m -> {
                    assertThat(m.cachedBalance()).isEqualTo(999_999);
                    assertThat(m.derivedBalance()).isEqualTo(1_000);
                });
    }

    @Test
    void reconciliationIsAdminOnly() {
        Session alice = api.registerCustomer();

        ResponseEntity<ApiError> response = api.call(HttpMethod.GET, "/api/admin/reconciliation",
                alice.accessToken(), null, ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void ledgerEntriesStayImmutableEvenThroughTheRepository() {
        Session admin = api.createAdmin();
        AccountResponse account = api.openAccount(api.registerCustomer(), "INR");
        DepositResponse deposit = api.deposit(admin, account.id(), 100);

        assertThatThrownBy(() -> ledger.deleteAll(ledger.findByTransferId(deposit.transferId())))
                .isInstanceOf(DataAccessException.class);
    }
}
