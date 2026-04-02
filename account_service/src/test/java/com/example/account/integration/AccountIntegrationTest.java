package com.example.account.integration;

import com.example.account.config.DynamoDbTestConfig;
import com.example.account.dto.AccountRequestDTO;
import com.example.account.dto.AccountResponseDTO;
import com.example.account.enums.AccountStatus;
import com.example.account.enums.AccountType;
import com.example.account.enums.Currency;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestTemplate;

import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpEntity;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, classes = {DynamoDbTestConfig.class})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@ActiveProfiles("test")
@AutoConfigureTestRestTemplate
public class AccountIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    
    private final TestProperties props;

    @Autowired
    public AccountIntegrationTest(TestProperties props) {
        this.props = props;
    }

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AccountIntegrationTest.class);

    // Shared state across ordered tests
    private static String createdAccountID;
    private static final String TEST_CLIENT_ID = "client-test-001";
    private String jwtToken;

    // -------------------------------------------------------------------------
    // Helper: builds a valid AccountRequestDTO
    // -------------------------------------------------------------------------
    private AccountRequestDTO buildRequest(String clientID, AccountType type,
                                           AccountStatus status, double deposit,
                                           Currency currency, int branchID) {
        AccountRequestDTO req = new AccountRequestDTO();
        req.setClientID(clientID);
        req.setAccountType(type);
        req.setAccountStatus(status);
        req.setInitialDeposit(deposit);
        req.setCurrency(currency);
        req.setBranchID(branchID);
        return req;
    }


    @BeforeEach
    public void getJwtToken() {
        RestTemplate jwtRestTemplate = new RestTemplate();
        // make call to get token
        ResponseEntity<String> response = jwtRestTemplate.getForEntity(props.getJwtIssueUrl(), String.class);
        // Quick and dirty console logging
        log.info("Auth Server returned Status: {}", response.getStatusCode());
        log.info("Auth Server returned Token: {}", response.getBody());
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        jwtToken = response.getBody().split(":")[1].split(",")[0];
        jwtToken = jwtToken.substring(1, jwtToken.length() - 1);
    }   

    // =========================================================================
    // POST /api/v1/accounts — Create Account
    // =========================================================================

    @Test
    @Order(1)
    public void createAccount_withValidRequest_returns200AndBody() {
        AccountRequestDTO request = buildRequest(
                TEST_CLIENT_ID, AccountType.SAVINGS, AccountStatus.ACTIVE,
                1000.00, Currency.USD, 1);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(jwtToken);

        HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(request, headers);

        ResponseEntity<AccountResponseDTO> response =
                restTemplate.postForEntity("/api/v1/accounts", entity, AccountResponseDTO.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);

        AccountResponseDTO body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getAccountID()).isNotNull().isNotEmpty();
        assertThat(body.getClientID()).isEqualTo(TEST_CLIENT_ID);
        assertThat(body.getAccountType()).isEqualTo(AccountType.SAVINGS);
        assertThat(body.getAccountStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(body.getInitialDeposit()).isEqualTo(1000.00);
        assertThat(body.getCurrency()).isEqualTo(Currency.USD);
        assertThat(body.getBranchID()).isEqualTo(1);
        assertThat(body.getOpeningDate()).isNotNull();

        // Persist ID for downstream tests
        createdAccountID = body.getAccountID();
    }

    @Test
    @Order(2)
    public void createAccount_withDifferentAccountType_returnsCorrectType() {
        AccountRequestDTO request = buildRequest(
                TEST_CLIENT_ID, AccountType.CHECKING, AccountStatus.ACTIVE,
                500.00, Currency.EUR, 2);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(jwtToken);

        HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(request, headers);

        ResponseEntity<AccountResponseDTO> response =
                restTemplate.postForEntity("/api/v1/accounts", entity, AccountResponseDTO.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getAccountType()).isEqualTo(AccountType.CHECKING);
        assertThat(response.getBody().getCurrency()).isEqualTo(Currency.EUR);
    }

    @Test
    @Order(3)
    public void createAccount_withZeroInitialDeposit_returns200() {
        AccountRequestDTO request = buildRequest(
                TEST_CLIENT_ID, AccountType.SAVINGS, AccountStatus.ACTIVE,
                0.00, Currency.USD, 1);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(jwtToken);

        HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(request, headers);

        ResponseEntity<AccountResponseDTO> response =
                restTemplate.postForEntity("/api/v1/accounts", entity, AccountResponseDTO.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getInitialDeposit()).isEqualTo(0.00);
    }

    @Test
    @Order(4)
    public void createAccount_withPendingStatus_storesPendingStatus() {
        AccountRequestDTO request = buildRequest(
                "client-pending-001", AccountType.SAVINGS, AccountStatus.PENDING,
                250.00, Currency.USD, 3);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(jwtToken);

        HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(request, headers);

        ResponseEntity<AccountResponseDTO> response =
                restTemplate.postForEntity("/api/v1/accounts", entity, AccountResponseDTO.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getAccountStatus()).isEqualTo(AccountStatus.PENDING);
    }

    // =========================================================================
    // GET /api/v1/accounts — Get All Accounts
    // =========================================================================

    @Test
    @Order(5)
    public void getAllAccounts_afterCreations_returnsNonEmptyList() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(jwtToken);

        HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(headers);
        ResponseEntity<List<AccountResponseDTO>> response = restTemplate.exchange(
                "/api/v1/accounts",
                HttpMethod.GET,
                entity,
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull().isNotEmpty();
    }

    @Test
    @Order(6)
    public void getAllAccounts_eachItemHasRequiredFields() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(jwtToken);

        HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(headers);
        ResponseEntity<List<AccountResponseDTO>> response = restTemplate.exchange(
                "/api/v1/accounts",
                HttpMethod.GET,
                entity,
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<AccountResponseDTO> accounts = response.getBody();
        assertThat(accounts).isNotNull();

        for (AccountResponseDTO account : accounts) {
            assertThat(account.getAccountID()).isNotNull().isNotEmpty();
            assertThat(account.getClientID()).isNotNull().isNotEmpty();
            assertThat(account.getAccountType()).isNotNull();
            assertThat(account.getAccountStatus()).isNotNull();
            assertThat(account.getOpeningDate()).isNotNull();
            assertThat(account.getCurrency()).isNotNull();
        }
    }

    // =========================================================================
    // GET /api/v1/accounts/{clientID} — Get Accounts by Client ID
    // =========================================================================

    @Test
    @Order(7)
    public void getAccountByClientID_withExistingClient_returnsAccounts() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(jwtToken);

        HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(headers);
        ResponseEntity<List<AccountResponseDTO>> response = restTemplate.exchange(
                "/api/v1/accounts/" + TEST_CLIENT_ID,
                HttpMethod.GET,
                entity,
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<AccountResponseDTO> accounts = response.getBody();
        assertThat(accounts).isNotNull().isNotEmpty();
        accounts.forEach(a -> assertThat(a.getClientID()).isEqualTo(TEST_CLIENT_ID));
    }

    @Test
    @Order(8)
    public void getAccountByClientID_returnsOnlyAccountsBelongingToClient() {
        String uniqueClientID = "client-unique-" + System.currentTimeMillis();

        AccountRequestDTO request = buildRequest(
                uniqueClientID, AccountType.SAVINGS, AccountStatus.ACTIVE,
                750.00, Currency.USD, 1);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(jwtToken);

        HttpEntity<AccountRequestDTO> postEntity = new HttpEntity<>(request, headers);
        // Create one account for the unique client
        restTemplate.postForEntity("/api/v1/accounts", postEntity, AccountResponseDTO.class);

        HttpEntity<AccountRequestDTO> getEntity = new HttpEntity<>(request, headers);
        // Query that specific client
        ResponseEntity<List<AccountResponseDTO>> response = restTemplate.exchange(
                "/api/v1/accounts/" + uniqueClientID,
                HttpMethod.GET,
                getEntity,
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<AccountResponseDTO> accounts = response.getBody();
        assertThat(accounts).isNotNull().hasSize(1);
        assertThat(accounts.get(0).getClientID()).isEqualTo(uniqueClientID);
    }

    @Test
    @Order(9)
    public void getAccountByClientID_withNonExistentClient_returnsEmptyList() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(jwtToken);

        HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(headers);
        ResponseEntity<List<AccountResponseDTO>> response = restTemplate.exchange(
                "/api/v1/accounts/non-existent-client-xyz",
                HttpMethod.GET,
                entity,
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull().isEmpty();
    }

    @Test
    @Order(10)
    public void getAccountByClientID_multipleAccountsForSameClient_returnsAll() {
        String multiClientID = "client-multi-" + System.currentTimeMillis();

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(jwtToken);

        // Create 3 accounts for same client
        for (int i = 0; i < 3; i++) {
            AccountRequestDTO request = buildRequest(
                    multiClientID, AccountType.SAVINGS, AccountStatus.ACTIVE,
                    100.0 * (i + 1), Currency.USD, i + 1);
            HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(request, headers);
            restTemplate.postForEntity("/api/v1/accounts", entity, AccountResponseDTO.class);
        }

        HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(headers);

        ResponseEntity<List<AccountResponseDTO>> response = restTemplate.exchange(
                "/api/v1/accounts/" + multiClientID,
                HttpMethod.GET,
                entity,
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull().hasSize(3);
    }

    // =========================================================================
    // DELETE /api/v1/accounts/{accountID} — Delete Account
    // =========================================================================

    @Test
    @Order(11)
    public void deleteAccount_withValidAccountID_returns200AndDeletedAccount() {
        assertThat(createdAccountID).isNotNull();

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(jwtToken);

        HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(headers);

        ResponseEntity<AccountResponseDTO> response = restTemplate.exchange(
                "/api/v1/accounts/" + createdAccountID,
                HttpMethod.DELETE,
                entity,
                AccountResponseDTO.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);

        AccountResponseDTO deleted = response.getBody();
        assertThat(deleted).isNotNull();
        assertThat(deleted.getAccountID()).isEqualTo(createdAccountID);
        assertThat(deleted.getClientID()).isEqualTo(TEST_CLIENT_ID);
    }

    @Test
    @Order(12)
    public void deleteAccount_deletedAccountIsNoLongerInClientList() {
        assertThat(createdAccountID).isNotNull();

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(jwtToken);

        HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(headers);

        // Confirm the deleted account is absent from the client's account list
        ResponseEntity<List<AccountResponseDTO>> response = restTemplate.exchange(
                "/api/v1/accounts/" + TEST_CLIENT_ID,
                HttpMethod.GET,
                entity,
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<AccountResponseDTO> accounts = response.getBody();
        assertThat(accounts).isNotNull();

        boolean deletedExists = accounts.stream()
                .anyMatch(a -> a.getAccountID().equals(createdAccountID));
        assertThat(deletedExists).isFalse();
    }

    @Test
    @Order(13)
    public void deleteAccount_createdAndImmediatelyDeleted_isRemovedFromAllAccounts() {
        // Create a fresh account
        AccountRequestDTO request = buildRequest(
                "client-delete-test", AccountType.CHECKING, AccountStatus.ACTIVE,
                300.00, Currency.USD, 5);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(jwtToken);

        HttpEntity<AccountRequestDTO> postEntity = new HttpEntity<>(request, headers);
        ResponseEntity<AccountResponseDTO> createResponse =
                restTemplate.postForEntity("/api/v1/accounts", postEntity, AccountResponseDTO.class);
        assertThat(createResponse.getStatusCode()).isEqualTo(HttpStatus.OK);

        String newAccountID = createResponse.getBody().getAccountID();
        HttpEntity<AccountRequestDTO> deleteEntity = new HttpEntity<>(headers);
        // Delete it
        restTemplate.exchange(
                "/api/v1/accounts/" + newAccountID,
                HttpMethod.DELETE,
                deleteEntity,
                AccountResponseDTO.class);

        // Verify it's gone from the full list
        ResponseEntity<List<AccountResponseDTO>> allResponse = restTemplate.exchange(
                "/api/v1/accounts",
                HttpMethod.GET,
                deleteEntity,
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});
        boolean stillPresent = allResponse.getBody().stream()
                .anyMatch(a -> a.getAccountID().equals(newAccountID));
        assertThat(stillPresent).isFalse();
    }

    // =========================================================================
    // Round-trip / End-to-end scenarios
    // =========================================================================

    @Test
    @Order(14)
    public void endToEnd_createReadDelete_fullLifecycle() {
        String clientID = "client-lifecycle-" + System.currentTimeMillis();

        // 1. Create
        AccountRequestDTO request = buildRequest(
                clientID, AccountType.SAVINGS, AccountStatus.ACTIVE,
                5000.00, Currency.USD, 10);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(jwtToken);
        HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(request, headers);
        ResponseEntity<AccountResponseDTO> createResp =
                restTemplate.postForEntity("/api/v1/accounts", entity, AccountResponseDTO.class);

        assertThat(createResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        String accountID = createResp.getBody().getAccountID();

        HttpEntity<AccountRequestDTO> listEntity = new HttpEntity<>(headers);

        // 2. Verify it appears in the client's list
        ResponseEntity<List<AccountResponseDTO>> listResp = restTemplate.exchange(
                "/api/v1/accounts/" + clientID,
                HttpMethod.GET,
                listEntity,
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        assertThat(listResp.getBody()).extracting(AccountResponseDTO::getAccountID)
                .contains(accountID);

        // 3. Verify it appears in the global list
        ResponseEntity<List<AccountResponseDTO>> allResp = restTemplate.exchange(
                "/api/v1/accounts",
                HttpMethod.GET,
                listEntity,
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        assertThat(allResp.getBody()).extracting(AccountResponseDTO::getAccountID)
                .contains(accountID);

        // 4. Delete
        ResponseEntity<AccountResponseDTO> deleteResp = restTemplate.exchange(
                "/api/v1/accounts/" + accountID,
                HttpMethod.DELETE,
                listEntity,
                AccountResponseDTO.class);
        assertThat(deleteResp.getStatusCode()).isEqualTo(HttpStatus.OK);

        // 5. Confirm removal from client list
        ResponseEntity<List<AccountResponseDTO>> postDeleteResp = restTemplate.exchange(
                "/api/v1/accounts/" + clientID,
                HttpMethod.GET,
                listEntity,
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});
        assertThat(postDeleteResp.getBody()).extracting(AccountResponseDTO::getAccountID)
                .doesNotContain(accountID);
    }

    @Test
    @Order(15)
    public void createAccount_largeInitialDeposit_persistsCorrectly() {
        AccountRequestDTO request = buildRequest(
                "client-large-deposit", AccountType.SAVINGS, AccountStatus.ACTIVE,
                9_999_999.99, Currency.USD, 1);
        
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(jwtToken);
        HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(request, headers);

        ResponseEntity<AccountResponseDTO> response =
                restTemplate.postForEntity("/api/v1/accounts", entity, AccountResponseDTO.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().getInitialDeposit()).isEqualTo(9_999_999.99);
    }
}