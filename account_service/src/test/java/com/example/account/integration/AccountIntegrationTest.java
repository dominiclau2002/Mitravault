package com.example.account.integration;

import com.example.account.config.DynamoDbTestConfig;
import com.example.account.dto.AccountRequestDTO;
import com.example.account.dto.AccountResponseDTO;
import com.example.account.enums.AccountStatus;
import com.example.account.enums.AccountType;
import com.example.account.enums.Currency;

import com.example.account.repository.AccountRepository;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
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
import org.testcontainers.shaded.com.fasterxml.jackson.databind.JsonNode;
import org.testcontainers.shaded.com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpEntity;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, classes = {DynamoDbTestConfig.class})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@ActiveProfiles("test")
@AutoConfigureTestRestTemplate
public class AccountIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private AccountRepository accountRepository;

    private final TestProperties props;

    @Autowired
    public AccountIntegrationTest(TestProperties props) {
        this.props = props;
    }

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AccountIntegrationTest.class);

    // Shared state across ordered tests
    private static String createdAccountID;
    private static final String TEST_CLIENT_ID = "client-test-001";

    /** JWT for agent-1 (AGENT role) — all create/read/delete ops use this. */
    private String agentJwtToken;

    /** JWT for admin-001 (ADMIN role) — used for 403 rejection tests. */
    private String adminJwtToken;

    @BeforeAll
    public void ensureTableExists() {
        if (!accountRepository.checkUserTableExists()) {
            accountRepository.createTable();
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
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

    private HttpHeaders agentHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(agentJwtToken);
        return headers;
    }

    private HttpHeaders adminHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(adminJwtToken);
        return headers;
    }

    @BeforeEach
    public void fetchTokens() {
        RestTemplate jwtRestTemplate = new RestTemplate();

        // Agent token: sub=agent-1, groups=AGENT
        ResponseEntity<String> agentResp = jwtRestTemplate.getForEntity(props.getJwtIssueUrl(), String.class);
        log.info("Auth Server (agent) → status={} token={}", agentResp.getStatusCode(), agentResp.getBody());
        assertThat(agentResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        agentJwtToken = extractToken(agentResp.getBody());

        // Admin token: same issuer/aud, role=ADMIN
        String adminUrl = props.getJwtIssueUrl()
                .replace("groups=AGENT", "groups=ADMIN")
                .replace("sub=agent-1", "sub=admin-001");
        ResponseEntity<String> adminResp = jwtRestTemplate.getForEntity(adminUrl, String.class);
        log.info("Auth Server (admin) → status={} token={}", adminResp.getStatusCode(), adminResp.getBody());
        if (adminResp.getStatusCode().is2xxSuccessful()) {
            adminJwtToken = extractToken(adminResp.getBody());
        }
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private String extractToken(String body) {
        try {
                JsonNode node = MAPPER.readTree(body);
                if (node.has("access_token")) return node.get("access_token").asText();
                if (node.has("token"))        return node.get("token").asText();
                throw new IllegalStateException("No token field in auth response: " + body);
        } catch (Exception e) {
                throw new RuntimeException("Failed to parse token from: " + body, e);
        }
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

        HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(request, agentHeaders());

        ResponseEntity<AccountResponseDTO> response =
                restTemplate.postForEntity("/api/v1/accounts", entity, AccountResponseDTO.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);

        AccountResponseDTO body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getAccountID()).isNotNull().isNotEmpty();
        assertThat(body.getClientID()).isEqualTo(TEST_CLIENT_ID);
        assertThat(body.getAgentID()).isNotNull().isNotEmpty();
        assertThat(body.getAccountType()).isEqualTo(AccountType.SAVINGS);
        assertThat(body.getAccountStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(body.getInitialDeposit()).isEqualTo(1000.00);
        assertThat(body.getCurrency()).isEqualTo(Currency.USD);
        assertThat(body.getBranchID()).isEqualTo(1);
        assertThat(body.getOpeningDate()).isNotNull();

        createdAccountID = body.getAccountID();
    }

    @Test
    @Order(2)
    public void createAccount_withDifferentAccountType_returnsCorrectType() {
        AccountRequestDTO request = buildRequest(
                TEST_CLIENT_ID, AccountType.CHECKING, AccountStatus.ACTIVE,
                500.00, Currency.EUR, 2);

        HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(request, agentHeaders());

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

        HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(request, agentHeaders());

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

        HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(request, agentHeaders());

        ResponseEntity<AccountResponseDTO> response =
                restTemplate.postForEntity("/api/v1/accounts", entity, AccountResponseDTO.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getAccountStatus()).isEqualTo(AccountStatus.PENDING);
    }

    @Test
    @Order(5)
    public void createAccount_adminRole_returns403() {
        if (adminJwtToken == null) {
            log.warn("Skipping admin rejection test: admin JWT not available from test auth server");
            return;
        }

        AccountRequestDTO request = buildRequest(
                TEST_CLIENT_ID, AccountType.SAVINGS, AccountStatus.ACTIVE,
                100.00, Currency.USD, 1);

        HttpEntity<AccountRequestDTO> entity = new HttpEntity<>(request, adminHeaders());

        ResponseEntity<Map> response =
                restTemplate.postForEntity("/api/v1/accounts", entity, Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    // =========================================================================
    // GET /api/v1/accounts — Get All Accounts (agent-scoped)
    // =========================================================================

    @Test
    @Order(6)
    public void getAllAccounts_afterCreations_returnsNonEmptyList() {
        HttpEntity<Void> entity = new HttpEntity<>(agentHeaders());

        ResponseEntity<List<AccountResponseDTO>> response = restTemplate.exchange(
                "/api/v1/accounts",
                HttpMethod.GET,
                entity,
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        // Returns only accounts created by the calling agent — non-empty because Orders 1-4 created accounts
        assertThat(response.getBody()).isNotNull().isNotEmpty();
    }

    @Test
    @Order(7)
    public void getAllAccounts_eachItemBelongsToCallingAgent() {
        HttpEntity<Void> entity = new HttpEntity<>(agentHeaders());

        ResponseEntity<List<AccountResponseDTO>> response = restTemplate.exchange(
                "/api/v1/accounts",
                HttpMethod.GET,
                entity,
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<AccountResponseDTO> accounts = response.getBody();
        assertThat(accounts).isNotNull();

        // All returned accounts must have required fields and belong to this agent
        String agentId = accounts.get(0).getAgentID();
        for (AccountResponseDTO account : accounts) {
            assertThat(account.getAccountID()).isNotNull().isNotEmpty();
            assertThat(account.getClientID()).isNotNull().isNotEmpty();
            assertThat(account.getAccountType()).isNotNull();
            assertThat(account.getAccountStatus()).isNotNull();
            assertThat(account.getOpeningDate()).isNotNull();
            assertThat(account.getCurrency()).isNotNull();
            assertThat(account.getAgentID()).isEqualTo(agentId); // scoped to one agent
        }
    }

    @Test
    @Order(8)
    public void getAllAccounts_adminRole_returns403() {
        if (adminJwtToken == null) {
            log.warn("Skipping admin rejection test: admin JWT not available from test auth server");
            return;
        }

        HttpEntity<Void> entity = new HttpEntity<>(adminHeaders());

        ResponseEntity<Map> response = restTemplate.exchange(
                "/api/v1/accounts",
                HttpMethod.GET,
                entity,
                new ParameterizedTypeReference<Map>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    // =========================================================================
    // GET /api/v1/accounts/{clientID} — Get Accounts by Client ID (agent-scoped)
    // =========================================================================

    @Test
    @Order(9)
    public void getAccountByClientID_withExistingClient_returnsAccounts() {
        HttpEntity<Void> entity = new HttpEntity<>(agentHeaders());

        ResponseEntity<List<AccountResponseDTO>> response = restTemplate.exchange(
                "/api/v1/accounts/" + TEST_CLIENT_ID,
                HttpMethod.GET,
                entity,
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<AccountResponseDTO> accounts = response.getBody();
        assertThat(accounts).isNotNull().isNotEmpty();
        // All returned accounts belong to the queried client AND were created by this agent
        accounts.forEach(a -> assertThat(a.getClientID()).isEqualTo(TEST_CLIENT_ID));
    }

    @Test
    @Order(10)
    public void getAccountByClientID_returnsOnlyAccountsCreatedByCallingAgent() {
        String uniqueClientID = "client-unique-" + System.currentTimeMillis();

        AccountRequestDTO request = buildRequest(
                uniqueClientID, AccountType.SAVINGS, AccountStatus.ACTIVE,
                750.00, Currency.USD, 1);

        // Create one account for the unique client using agent JWT
        restTemplate.postForEntity("/api/v1/accounts",
                new HttpEntity<>(request, agentHeaders()), AccountResponseDTO.class);

        // Query that client — agent should see the account they just created
        ResponseEntity<List<AccountResponseDTO>> response = restTemplate.exchange(
                "/api/v1/accounts/" + uniqueClientID,
                HttpMethod.GET,
                new HttpEntity<>(agentHeaders()),
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<AccountResponseDTO> accounts = response.getBody();
        assertThat(accounts).isNotNull().hasSize(1);
        assertThat(accounts.get(0).getClientID()).isEqualTo(uniqueClientID);
    }

    @Test
    @Order(11)
    public void getAccountByClientID_withNonExistentClient_returnsEmptyList() {
        HttpEntity<Void> entity = new HttpEntity<>(agentHeaders());

        ResponseEntity<List<AccountResponseDTO>> response = restTemplate.exchange(
                "/api/v1/accounts/non-existent-client-xyz",
                HttpMethod.GET,
                entity,
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull().isEmpty();
    }

    @Test
    @Order(12)
    public void getAccountByClientID_multipleAccountsForSameClient_returnsAll() {
        String multiClientID = "client-multi-" + System.currentTimeMillis();

        // Create 3 accounts for same client with the agent JWT
        for (int i = 0; i < 3; i++) {
            AccountRequestDTO request = buildRequest(
                    multiClientID, AccountType.SAVINGS, AccountStatus.ACTIVE,
                    100.0 * (i + 1), Currency.USD, i + 1);
            restTemplate.postForEntity("/api/v1/accounts",
                    new HttpEntity<>(request, agentHeaders()), AccountResponseDTO.class);
        }

        ResponseEntity<List<AccountResponseDTO>> response = restTemplate.exchange(
                "/api/v1/accounts/" + multiClientID,
                HttpMethod.GET,
                new HttpEntity<>(agentHeaders()),
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull().hasSize(3);
    }

    @Test
    @Order(13)
    public void getAccountByClientID_adminRole_returns403() {
        if (adminJwtToken == null) {
            log.warn("Skipping admin rejection test: admin JWT not available from test auth server");
            return;
        }

        HttpEntity<Void> entity = new HttpEntity<>(adminHeaders());

        ResponseEntity<Map> response = restTemplate.exchange(
                "/api/v1/accounts/" + TEST_CLIENT_ID,
                HttpMethod.GET,
                entity,
                new ParameterizedTypeReference<Map>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    // =========================================================================
    // DELETE /api/v1/accounts/{accountID} — Delete Account
    // =========================================================================

    @Test
    @Order(14)
    public void deleteAccount_withValidAccountID_returns200AndDeletedAccount() {
        assertThat(createdAccountID).isNotNull();

        ResponseEntity<AccountResponseDTO> response = restTemplate.exchange(
                "/api/v1/accounts/" + createdAccountID,
                HttpMethod.DELETE,
                new HttpEntity<>(agentHeaders()),
                AccountResponseDTO.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);

        AccountResponseDTO deleted = response.getBody();
        assertThat(deleted).isNotNull();
        assertThat(deleted.getAccountID()).isEqualTo(createdAccountID);
        assertThat(deleted.getClientID()).isEqualTo(TEST_CLIENT_ID);
    }

    @Test
    @Order(15)
    public void deleteAccount_deletedAccountIsNoLongerInClientList() {
        assertThat(createdAccountID).isNotNull();

        // createdAccountID was deleted in Order 14; it should no longer appear in the agent's view
        ResponseEntity<List<AccountResponseDTO>> response = restTemplate.exchange(
                "/api/v1/accounts/" + TEST_CLIENT_ID,
                HttpMethod.GET,
                new HttpEntity<>(agentHeaders()),
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<AccountResponseDTO> accounts = response.getBody();
        assertThat(accounts).isNotNull();

        boolean deletedExists = accounts.stream()
                .anyMatch(a -> a.getAccountID().equals(createdAccountID));
        assertThat(deletedExists).isFalse();
    }

    @Test
    @Order(16)
    public void deleteAccount_createdAndImmediatelyDeleted_isRemovedFromAgentList() {
        AccountRequestDTO request = buildRequest(
                "client-delete-test", AccountType.CHECKING, AccountStatus.ACTIVE,
                300.00, Currency.USD, 5);

        ResponseEntity<AccountResponseDTO> createResponse =
                restTemplate.postForEntity("/api/v1/accounts",
                        new HttpEntity<>(request, agentHeaders()), AccountResponseDTO.class);
        assertThat(createResponse.getStatusCode()).isEqualTo(HttpStatus.OK);

        String newAccountID = createResponse.getBody().getAccountID();

        // Delete it
        restTemplate.exchange(
                "/api/v1/accounts/" + newAccountID,
                HttpMethod.DELETE,
                new HttpEntity<>(agentHeaders()),
                AccountResponseDTO.class);

        // Verify it's gone from the agent's full list
        ResponseEntity<List<AccountResponseDTO>> allResponse = restTemplate.exchange(
                "/api/v1/accounts",
                HttpMethod.GET,
                new HttpEntity<>(agentHeaders()),
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        boolean stillPresent = allResponse.getBody().stream()
                .anyMatch(a -> a.getAccountID().equals(newAccountID));
        assertThat(stillPresent).isFalse();
    }

    @Test
    @Order(17)
    public void deleteAccount_adminRole_returns403() {
        if (adminJwtToken == null) {
            log.warn("Skipping admin rejection test: admin JWT not available from test auth server");
            return;
        }

        // Create an account first (as agent) to have something to attempt to delete
        AccountRequestDTO request = buildRequest(
                "client-admin-delete-test", AccountType.SAVINGS, AccountStatus.ACTIVE,
                100.00, Currency.USD, 1);
        ResponseEntity<AccountResponseDTO> createResp =
                restTemplate.postForEntity("/api/v1/accounts",
                        new HttpEntity<>(request, agentHeaders()), AccountResponseDTO.class);
        assertThat(createResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        String targetAccountID = createResp.getBody().getAccountID();

        // Attempt to delete as admin — must be rejected
        ResponseEntity<Map> response = restTemplate.exchange(
                "/api/v1/accounts/" + targetAccountID,
                HttpMethod.DELETE,
                new HttpEntity<>(adminHeaders()),
                new ParameterizedTypeReference<Map>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    // =========================================================================
    // Round-trip / End-to-end scenarios
    // =========================================================================

    @Test
    @Order(18)
    public void endToEnd_createReadDelete_fullLifecycle() {
        String clientID = "client-lifecycle-" + System.currentTimeMillis();

        // 1. Create
        AccountRequestDTO request = buildRequest(
                clientID, AccountType.SAVINGS, AccountStatus.ACTIVE,
                5000.00, Currency.USD, 10);
        ResponseEntity<AccountResponseDTO> createResp =
                restTemplate.postForEntity("/api/v1/accounts",
                        new HttpEntity<>(request, agentHeaders()), AccountResponseDTO.class);

        assertThat(createResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        String accountID = createResp.getBody().getAccountID();

        // 2. Verify it appears in the client's agent-scoped list
        ResponseEntity<List<AccountResponseDTO>> listResp = restTemplate.exchange(
                "/api/v1/accounts/" + clientID,
                HttpMethod.GET,
                new HttpEntity<>(agentHeaders()),
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        assertThat(listResp.getBody()).extracting(AccountResponseDTO::getAccountID)
                .contains(accountID);

        // 3. Verify it appears in the agent's own full list
        ResponseEntity<List<AccountResponseDTO>> allResp = restTemplate.exchange(
                "/api/v1/accounts",
                HttpMethod.GET,
                new HttpEntity<>(agentHeaders()),
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});

        assertThat(allResp.getBody()).extracting(AccountResponseDTO::getAccountID)
                .contains(accountID);

        // 4. Delete
        ResponseEntity<AccountResponseDTO> deleteResp = restTemplate.exchange(
                "/api/v1/accounts/" + accountID,
                HttpMethod.DELETE,
                new HttpEntity<>(agentHeaders()),
                AccountResponseDTO.class);
        assertThat(deleteResp.getStatusCode()).isEqualTo(HttpStatus.OK);

        // 5. Confirm removal from client list
        ResponseEntity<List<AccountResponseDTO>> postDeleteResp = restTemplate.exchange(
                "/api/v1/accounts/" + clientID,
                HttpMethod.GET,
                new HttpEntity<>(agentHeaders()),
                new ParameterizedTypeReference<List<AccountResponseDTO>>() {});
        assertThat(postDeleteResp.getBody()).extracting(AccountResponseDTO::getAccountID)
                .doesNotContain(accountID);
    }

    @Test
    @Order(19)
    public void createAccount_largeInitialDeposit_persistsCorrectly() {
        AccountRequestDTO request = buildRequest(
                "client-large-deposit", AccountType.SAVINGS, AccountStatus.ACTIVE,
                9_999_999.99, Currency.USD, 1);

        ResponseEntity<AccountResponseDTO> response =
                restTemplate.postForEntity("/api/v1/accounts",
                        new HttpEntity<>(request, agentHeaders()), AccountResponseDTO.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().getInitialDeposit()).isEqualTo(9_999_999.99);
    }
}
