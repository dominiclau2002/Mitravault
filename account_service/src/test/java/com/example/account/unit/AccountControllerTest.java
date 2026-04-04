package com.example.account.unit;

import com.example.account.controller.AccountController;
import com.example.account.dto.AccountRequestDTO;
import com.example.account.dto.AccountResponseDTO;
import com.example.account.enums.AccountStatus;
import com.example.account.enums.AccountType;
import com.example.account.enums.Currency;
import com.example.account.exception.ForbiddenException;
import com.example.account.exception.NotFoundException;
import com.example.account.service.AccountService;

import com.example.account.config.CognitoJwtValidatorConfig;
import com.example.account.config.HttpSecurityConfig;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AccountController.class)
@ActiveProfiles("test")
@Import(HttpSecurityConfig.class)   
class AccountControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AccountService accountService;

    @MockitoBean
    private JwtDecoder jwtDecoder;   // ← Add this alongside accountService
    // -------------------------------------------------------------------------
    // Fixtures
    // -------------------------------------------------------------------------

    private static final String AGENT_ID  = "agent-001";
    private static final String CLIENT_ID = "client-123";

    /** JWT for an AGENT actor (the only role permitted on account endpoints). */
    private static JwtRequestPostProcessor agentJwt() {
        return jwt().jwt(j -> j.subject(AGENT_ID).claim("cognito:groups", List.of("AGENT")));
    }

    /** JWT for an ADMIN actor — every account endpoint must reject this with 403. */
    private static JwtRequestPostProcessor adminJwt() {
        return jwt().jwt(j -> j.subject("admin-001").claim("cognito:groups", List.of("ADMIN")));
    }

    private AccountResponseDTO sampleAccount(String accountId) {
        AccountResponseDTO dto = new AccountResponseDTO();
        dto.setAccountID(accountId);
        dto.setClientID(CLIENT_ID);
        dto.setAgentID(AGENT_ID);
        dto.setAccountType(AccountType.SAVINGS);
        dto.setAccountStatus(AccountStatus.ACTIVE);
        dto.setInitialDeposit(1000.00);
        dto.setCurrency(Currency.USD);
        dto.setBranchID(1);
        dto.setOpeningDate(LocalDate.now());
        return dto;
    }

    private static final String CREATE_BODY = """
            {
                "clientID": "client-123",
                "accountType": "SAVINGS",
                "accountStatus": "ACTIVE",
                "initialDeposit": 1000.00,
                "currency": "USD",
                "branchID": 1
            }
            """;

    // =========================================================================
    // POST /api/v1/accounts — createAccount
    // =========================================================================

    @Nested
    class CreateAccount {

        @Test
        void agent_createsAccount_returns200WithBody() throws Exception {
            String accountId = UUID.randomUUID().toString();
            when(accountService.createAccount(any(), any())).thenReturn(sampleAccount(accountId));

            mockMvc.perform(post("/api/v1/accounts")
                            .with(agentJwt())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(CREATE_BODY))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.accountID").value(accountId))
                    .andExpect(jsonPath("$.clientID").value(CLIENT_ID))
                    .andExpect(jsonPath("$.agentID").value(AGENT_ID))
                    .andExpect(jsonPath("$.accountType").value("SAVINGS"))
                    .andExpect(jsonPath("$.currency").value("USD"));

            verify(accountService).createAccount(any(AccountRequestDTO.class), any());
        }

        @Test
        void forbidden_serviceThrowsForbidden_returns403() throws Exception {
            when(accountService.createAccount(any(), any()))
                    .thenThrow(new ForbiddenException("Only agents may perform this operation"));

            mockMvc.perform(post("/api/v1/accounts")
                            .with(adminJwt())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(CREATE_BODY))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.message").value("Only agents may perform this operation"));
        }

        @Test
        void malformedJson_returns400() throws Exception {
            mockMvc.perform(post("/api/v1/accounts")
                            .with(agentJwt())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{ invalid json }"))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(accountService);
        }

        @Test
        void noAuth_returns401() throws Exception {
            mockMvc.perform(post("/api/v1/accounts")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(CREATE_BODY))
                    .andExpect(status().isUnauthorized());

            verifyNoInteractions(accountService);
        }
    }

    // =========================================================================
    // GET /api/v1/accounts/{clientID} — getAccountByClientID
    // =========================================================================

    @Nested
    class GetAccountByClientID {

        @Test
        void agent_returnsAccountList_200() throws Exception {
            String accountId = UUID.randomUUID().toString();
            when(accountService.getAccountByClientID(eq(CLIENT_ID), any()))
                    .thenReturn(List.of(sampleAccount(accountId)));

            mockMvc.perform(get("/api/v1/accounts/{clientID}", CLIENT_ID)
                            .with(agentJwt()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].accountID").value(accountId))
                    .andExpect(jsonPath("$[0].clientID").value(CLIENT_ID));

            verify(accountService).getAccountByClientID(eq(CLIENT_ID), any());
        }

        @Test
        void agent_noAccounts_returnsEmptyList_200() throws Exception {
            when(accountService.getAccountByClientID(any(), any()))
                    .thenReturn(Collections.emptyList());

            mockMvc.perform(get("/api/v1/accounts/{clientID}", CLIENT_ID)
                            .with(agentJwt()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$").isEmpty());
        }

        @Test
        void forbidden_serviceThrowsForbidden_returns403() throws Exception {
            when(accountService.getAccountByClientID(any(), any()))
                    .thenThrow(new ForbiddenException("Only agents may perform this operation"));

            mockMvc.perform(get("/api/v1/accounts/{clientID}", CLIENT_ID)
                            .with(adminJwt()))
                    .andExpect(status().isForbidden());
        }

        @Test
        void noAuth_returns401() throws Exception {
            mockMvc.perform(get("/api/v1/accounts/{clientID}", CLIENT_ID))
                    .andExpect(status().isUnauthorized());
        }
    }

    // =========================================================================
    // GET /api/v1/accounts — getAllAccounts
    // =========================================================================

    @Nested
    class GetAllAccounts {

        @Test
        void agent_returnsAgentAccountList_200() throws Exception {
            String accountId = UUID.randomUUID().toString();
            when(accountService.getAllAccounts(any())).thenReturn(List.of(sampleAccount(accountId)));

            mockMvc.perform(get("/api/v1/accounts").with(agentJwt()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].agentID").value(AGENT_ID));

            verify(accountService).getAllAccounts(any());
        }

        @Test
        void forbidden_serviceThrowsForbidden_returns403() throws Exception {
            when(accountService.getAllAccounts(any()))
                    .thenThrow(new ForbiddenException("Only agents may perform this operation"));

            mockMvc.perform(get("/api/v1/accounts").with(adminJwt()))
                    .andExpect(status().isForbidden());
        }

        @Test
        void noAuth_returns401() throws Exception {
            mockMvc.perform(get("/api/v1/accounts"))
                    .andExpect(status().isUnauthorized());
        }
    }

    // =========================================================================
    // DELETE /api/v1/accounts/{accountID} — deleteAccount
    // =========================================================================

    @Nested
    class DeleteAccount {

        @Test
        void agent_ownsAccount_returns200WithDeletedBody() throws Exception {
            String accountId = UUID.randomUUID().toString();
            when(accountService.deleteAccount(eq(accountId), any())).thenReturn(sampleAccount(accountId));

            mockMvc.perform(delete("/api/v1/accounts/{accountID}", accountId)
                            .with(agentJwt()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.accountID").value(accountId))
                    .andExpect(jsonPath("$.clientID").value(CLIENT_ID));

            verify(accountService).deleteAccount(eq(accountId), any());
        }

        @Test
        void notFound_serviceThrowsNotFound_returns404() throws Exception {
            String accountId = UUID.randomUUID().toString();
            when(accountService.deleteAccount(eq(accountId), any()))
                    .thenThrow(new NotFoundException("Account not found: " + accountId));

            mockMvc.perform(delete("/api/v1/accounts/{accountID}", accountId)
                            .with(agentJwt()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Account not found: " + accountId));
        }

        @Test
        void forbidden_serviceThrowsForbidden_returns403() throws Exception {
            String accountId = UUID.randomUUID().toString();
            when(accountService.deleteAccount(any(), any()))
                    .thenThrow(new ForbiddenException("Only agents may perform this operation"));

            mockMvc.perform(delete("/api/v1/accounts/{accountID}", accountId)
                            .with(adminJwt()))
                    .andExpect(status().isForbidden());
        }

        @Test
        void noAuth_returns401() throws Exception {
            mockMvc.perform(delete("/api/v1/accounts/{accountID}", UUID.randomUUID()))
                    .andExpect(status().isUnauthorized());
        }
    }

    // =========================================================================
    // DELETE /api/v1/accounts/client/{clientID} — deleteAccountsByClientID
    // =========================================================================

    @Nested
    class DeleteAccountsByClientID {

        @Test
        void agent_deletesAll_returns200WithCount() throws Exception {
            when(accountService.deleteAllByClientID(eq(CLIENT_ID), any())).thenReturn(3);

            mockMvc.perform(delete("/api/v1/accounts/client/{clientID}", CLIENT_ID)
                            .with(agentJwt()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.deleted").value(3))
                    .andExpect(jsonPath("$.clientID").value(CLIENT_ID));

            verify(accountService).deleteAllByClientID(eq(CLIENT_ID), any());
        }

        @Test
        void agent_noAccountsForClient_returns200WithZero() throws Exception {
            when(accountService.deleteAllByClientID(any(), any())).thenReturn(0);

            mockMvc.perform(delete("/api/v1/accounts/client/{clientID}", CLIENT_ID)
                            .with(agentJwt()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.deleted").value(0));
        }

        @Test
        void forbidden_serviceThrowsForbidden_returns403() throws Exception {
            when(accountService.deleteAllByClientID(any(), any()))
                    .thenThrow(new ForbiddenException("Only agents may perform this operation"));

            mockMvc.perform(delete("/api/v1/accounts/client/{clientID}", CLIENT_ID)
                            .with(adminJwt()))
                    .andExpect(status().isForbidden());
        }

        @Test
        void noAuth_returns401() throws Exception {
            mockMvc.perform(delete("/api/v1/accounts/client/{clientID}", CLIENT_ID))
                    .andExpect(status().isUnauthorized());
        }
    }
}
