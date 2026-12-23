package com.vaultcore.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vaultcore.support.AbstractIntegrationTest;
import com.vaultcore.support.TestApi;
import com.vaultcore.support.TestApi.FundedAccount;
import com.vaultcore.support.TestApi.Session;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class TransactionHistoryIntegrationTest extends AbstractIntegrationTest {

    private static final String SYSTEM_INR = "00000000-0000-0000-0000-000000000001";

    @Autowired
    private TestApi api;
    @Autowired
    private ObjectMapper mapper;

    private Session admin;

    @BeforeEach
    void setUp() {
        admin = api.createAdmin();
    }

    private ResponseEntity<String> get(Session who, String path) {
        return api.call(HttpMethod.GET, path, who == null ? null : who.accessToken(), null, String.class);
    }

    private JsonNode page(Session who, UUID accountId, String query) throws Exception {
        ResponseEntity<String> response = get(who, "/api/accounts/" + accountId + "/transactions" + query);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return mapper.readTree(response.getBody());
    }

    @Test
    void showsNewestFirstWithDirectionAndCounterparty() throws Exception {
        FundedAccount alice = api.fundedAccount(admin, "INR", 10_000);   // 1 CREDIT from the bank
        FundedAccount bob = api.fundedAccount(admin, "INR", 0);
        api.transfer(alice.owner(), "k1-" + UUID.randomUUID(), alice.id(), bob.id(), 3_000);
        api.transfer(alice.owner(), "k2-" + UUID.randomUUID(), alice.id(), bob.id(), 1_000);

        JsonNode result = page(alice.owner(), alice.id(), "");

        assertThat(result.get("totalElements").asInt()).isEqualTo(3);
        JsonNode rows = result.get("content");
        assertThat(rows).hasSize(3);
        assertThat(rows.get(0).get("amountMinor").asLong()).isEqualTo(1_000);
        assertThat(rows.get(0).get("direction").asText()).isEqualTo("DEBIT");
        assertThat(rows.get(0).get("counterpartyAccountNumber").asText()).isEqualTo(bob.account().accountNumber());
        assertThat(rows.get(1).get("amountMinor").asLong()).isEqualTo(3_000);
        assertThat(rows.get(2).get("amountMinor").asLong()).isEqualTo(10_000);
        assertThat(rows.get(2).get("direction").asText()).isEqualTo("CREDIT");
        assertThat(rows.get(2).get("counterpartyAccountNumber").asText()).isEqualTo("SYSTEM-INR-0001");
    }

    @Test
    void receiverSeesACreditFromTheSender() throws Exception {
        FundedAccount alice = api.fundedAccount(admin, "INR", 10_000);
        FundedAccount bob = api.fundedAccount(admin, "INR", 0);
        api.transfer(alice.owner(), "k-" + UUID.randomUUID(), alice.id(), bob.id(), 2_500);

        JsonNode row = page(bob.owner(), bob.id(), "").get("content").get(0);

        assertThat(row.get("direction").asText()).isEqualTo("CREDIT");
        assertThat(row.get("amountMinor").asLong()).isEqualTo(2_500);
        assertThat(row.get("counterpartyAccountNumber").asText()).isEqualTo(alice.account().accountNumber());
    }

    @Test
    void paginatesWithoutOverlapOrGaps() throws Exception {
        FundedAccount alice = api.fundedAccount(admin, "INR", 0);
        for (int i = 0; i < 25; i++) {
            api.deposit(admin, alice.id(), 100 + i);
        }

        List<Long> allIds = new ArrayList<>();
        JsonNode first = page(alice.owner(), alice.id(), "?page=0&size=10");
        assertThat(first.get("totalElements").asInt()).isEqualTo(25);
        assertThat(first.get("totalPages").asInt()).isEqualTo(3);
        assertThat(first.get("size").asInt()).isEqualTo(10);
        for (int p = 0; p < 3; p++) {
            JsonNode content = page(alice.owner(), alice.id(), "?page=" + p + "&size=10").get("content");
            assertThat(content).hasSize(p < 2 ? 10 : 5);
            content.forEach(n -> allIds.add(n.get("id").asLong()));
        }

        assertThat(new HashSet<>(allIds)).hasSize(25);
        assertThat(allIds).isSortedAccordingTo((a, b) -> Long.compare(b, a));
        assertThat(page(alice.owner(), alice.id(), "?page=3&size=10").get("content")).isEmpty();
    }

    @Test
    void defaultsToTheFirstPageOfTwenty() throws Exception {
        FundedAccount alice = api.fundedAccount(admin, "INR", 100);

        JsonNode result = page(alice.owner(), alice.id(), "");

        assertThat(result.get("page").asInt()).isZero();
        assertThat(result.get("size").asInt()).isEqualTo(20);
    }

    @Test
    void emptyAccountHasEmptyHistory() throws Exception {
        FundedAccount alice = api.fundedAccount(admin, "INR", 0);

        JsonNode result = page(alice.owner(), alice.id(), "");

        assertThat(result.get("content")).isEmpty();
        assertThat(result.get("totalElements").asInt()).isZero();
    }

    @Test
    void invalidPagingParametersAre400() {
        FundedAccount alice = api.fundedAccount(admin, "INR", 100);
        String base = "/api/accounts/" + alice.id() + "/transactions";

        for (String bad : new String[]{"?size=0", "?size=101", "?page=-1", "?size=abc", "?page=x"}) {
            assertThat(get(alice.owner(), base + bad).getStatusCode()).as(bad).isEqualTo(HttpStatus.BAD_REQUEST);
        }
    }

    @Test
    void cannotReadSomeoneElsesHistory() {
        FundedAccount alice = api.fundedAccount(admin, "INR", 100);
        FundedAccount bob = api.fundedAccount(admin, "INR", 100);

        assertThat(get(bob.owner(), "/api/accounts/" + alice.id() + "/transactions").getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void systemAndUnknownAccountsAre404() {
        Session alice = api.registerCustomer();

        assertThat(get(alice, "/api/accounts/" + SYSTEM_INR + "/transactions").getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(get(alice, "/api/accounts/" + UUID.randomUUID() + "/transactions").getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void requiresLogin() {
        assertThat(get(null, "/api/accounts/" + UUID.randomUUID() + "/transactions").getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void historyOfTwoAccountsDoesNotMix() throws Exception {
        FundedAccount alice = api.fundedAccount(admin, "INR", 500);
        FundedAccount bob = api.fundedAccount(admin, "INR", 700);

        Set<Long> aliceIds = new HashSet<>();
        page(alice.owner(), alice.id(), "").get("content").forEach(n -> aliceIds.add(n.get("id").asLong()));
        Set<Long> bobIds = new HashSet<>();
        page(bob.owner(), bob.id(), "").get("content").forEach(n -> bobIds.add(n.get("id").asLong()));

        assertThat(aliceIds).hasSize(1).doesNotContainAnyElementsOf(bobIds);
    }
}
