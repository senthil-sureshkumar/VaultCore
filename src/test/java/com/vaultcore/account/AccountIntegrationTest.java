package com.vaultcore.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.vaultcore.account.dto.AccountResponse;
import com.vaultcore.account.dto.CreateAccountRequest;
import com.vaultcore.common.exception.ApiError;
import com.vaultcore.support.AbstractIntegrationTest;
import com.vaultcore.support.TestApi;
import com.vaultcore.support.TestApi.Session;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AccountIntegrationTest extends AbstractIntegrationTest {

    private static final String SYSTEM_INR_ACCOUNT = "00000000-0000-0000-0000-000000000001";

    @Autowired
    private TestApi api;

    @Test
    void customerCanOpenAccountOwnedByThemWithZeroBalance() {
        Session alice = api.registerCustomer();

        ResponseEntity<AccountResponse> response = api.call(HttpMethod.POST, "/api/accounts", alice.accessToken(),
                new CreateAccountRequest("INR"), AccountResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        AccountResponse account = response.getBody();
        assertThat(account.accountNumber()).startsWith("VC").hasSize(14);
        assertThat(account.currency()).isEqualTo("INR");
        assertThat(account.status()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(account.balanceMinor()).isZero();
    }

    @Test
    void unsupportedCurrencyIsRejected() {
        Session alice = api.registerCustomer();

        ResponseEntity<ApiError> response = api.call(HttpMethod.POST, "/api/accounts", alice.accessToken(),
                new CreateAccountRequest("XYZ"), ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().fieldErrors()).containsKey("currency");
    }

    @Test
    void accountEndpointsRequireLogin() {
        assertThat(api.call(HttpMethod.GET, "/api/accounts", null, null, String.class).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void customerSeesOnlyTheirOwnAccounts() {
        Session alice = api.registerCustomer();
        Session bob = api.registerCustomer();
        AccountResponse aliceAccount = api.openAccount(alice, "INR");
        api.openAccount(bob, "USD");

        AccountResponse[] aliceList = api.call(HttpMethod.GET, "/api/accounts", alice.accessToken(), null,
                AccountResponse[].class).getBody();

        assertThat(aliceList).extracting(AccountResponse::id).containsExactly(aliceAccount.id());
    }

    @Test
    void customerCanReadOwnAccountById() {
        Session alice = api.registerCustomer();
        AccountResponse account = api.openAccount(alice, "EUR");

        ResponseEntity<AccountResponse> response = api.call(HttpMethod.GET, "/api/accounts/" + account.id(),
                alice.accessToken(), null, AccountResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().id()).isEqualTo(account.id());
    }

    @Test
    void customerCannotReadSomeoneElsesAccount() {
        Session alice = api.registerCustomer();
        Session bob = api.registerCustomer();
        AccountResponse bobsAccount = api.openAccount(bob, "INR");

        ResponseEntity<ApiError> response = api.call(HttpMethod.GET, "/api/accounts/" + bobsAccount.id(),
                alice.accessToken(), null, ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void systemAccountIsInvisibleToCustomers() {
        Session alice = api.registerCustomer();

        ResponseEntity<ApiError> response = api.call(HttpMethod.GET, "/api/accounts/" + SYSTEM_INR_ACCOUNT,
                alice.accessToken(), null, ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void anyUserCanLookUpAnAccountByNumberAndLearnsOnlyAddressingDetails() {
        Session alice = api.registerCustomer();
        Session bob = api.registerCustomer();
        AccountResponse bobsAccount = api.openAccount(bob, "USD");

        ResponseEntity<String> response = api.call(HttpMethod.GET,
                "/api/accounts/lookup?accountNumber=" + bobsAccount.accountNumber(), alice.accessToken(), null,
                String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains(bobsAccount.id().toString()).contains("USD").contains("ACTIVE")
                .doesNotContain("balance").doesNotContain(bob.email());
    }

    @Test
    void lookupOfUnknownOrSystemAccountNumbersIs404() {
        Session alice = api.registerCustomer();

        for (String number : new String[]{"VC000000000000", "SYSTEM-INR-0001"}) {
            ResponseEntity<String> response = api.call(HttpMethod.GET, "/api/accounts/lookup?accountNumber=" + number,
                    alice.accessToken(), null, String.class);
            // The system number does not match the VC pattern at all (400); a well-formed unknown one is 404.
            assertThat(response.getStatusCode()).isIn(HttpStatus.NOT_FOUND, HttpStatus.BAD_REQUEST);
        }
        assertThat(api.call(HttpMethod.GET, "/api/accounts/lookup?accountNumber=VC000000000000",
                alice.accessToken(), null, String.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void lookupRejectsMalformedNumbersAndRequiresLogin() {
        Session alice = api.registerCustomer();

        assertThat(api.call(HttpMethod.GET, "/api/accounts/lookup?accountNumber=abc", alice.accessToken(), null,
                String.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(api.call(HttpMethod.GET, "/api/accounts/lookup", alice.accessToken(), null,
                String.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(api.call(HttpMethod.GET, "/api/accounts/lookup?accountNumber=VC000000000000", null, null,
                String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void unknownAccountIs404() {
        Session alice = api.registerCustomer();

        ResponseEntity<ApiError> response = api.call(HttpMethod.GET, "/api/accounts/" + UUID.randomUUID(),
                alice.accessToken(), null, ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void malformedAccountIdIs400NotAStackTrace() {
        Session alice = api.registerCustomer();

        ResponseEntity<String> response = api.call(HttpMethod.GET, "/api/accounts/not-a-uuid",
                alice.accessToken(), null, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).doesNotContain("Exception").doesNotContain("at com.");
    }

    @Test
    void unknownUrlIs404AsJsonNotAStackTrace() {
        Session alice = api.registerCustomer();

        ResponseEntity<ApiError> response = api.call(HttpMethod.GET, "/api/does-not-exist",
                alice.accessToken(), null, ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().status()).isEqualTo(404);
    }

    @Test
    void wrongHttpMethodIs405() {
        Session alice = api.registerCustomer();

        ResponseEntity<ApiError> response = api.call(HttpMethod.DELETE, "/api/accounts",
                alice.accessToken(), null, ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
    }
}
