package com.example.account.unit;

import com.example.account.dto.AccountRequestDTO;
import com.example.account.dto.AccountResponseDTO;
import com.example.account.enums.AccountStatus;
import com.example.account.enums.AccountType;
import com.example.account.enums.Currency;
import com.example.account.exception.ForbiddenException;
import com.example.account.exception.NotFoundException;
import com.example.account.repository.AccountRepository;
import com.example.account.security.RequestActor;
import com.example.account.security.UserRole;
import com.example.account.service.AccountService;
import com.example.account.service.LogPublisher;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccountServiceTest {

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private LogPublisher logPublisher;

    @InjectMocks
    private AccountService accountService;

    // -------------------------------------------------------------------------
    // Shared fixtures
    // -------------------------------------------------------------------------

    private AccountRequestDTO request;
    private AccountResponseDTO ownedAccount;   // agentID == AGENT_ID
    private AccountResponseDTO foreignAccount; // agentID != AGENT_ID
    private String accountId;

    private static final String AGENT_ID       = "agent-001";
    private static final String OTHER_AGENT_ID = "agent-999";
    private static final String CLIENT_ID      = "client-123";

    /** AGENT actor — the expected caller for all account endpoints. */
    private RequestActor agentActor() {
        return new RequestActor(AGENT_ID, EnumSet.of(UserRole.AGENT));
    }

    /** ADMIN actor — must be rejected by every account endpoint. */
    private RequestActor adminActor() {
        return new RequestActor("admin-001", EnumSet.of(UserRole.ADMIN));
    }

    @BeforeEach
    void setUp() {
        accountId = UUID.randomUUID().toString();

        request = new AccountRequestDTO();
        request.setClientID(CLIENT_ID);
        request.setAccountType(AccountType.SAVINGS);
        request.setAccountStatus(AccountStatus.ACTIVE);
        request.setInitialDeposit(1000.00);
        request.setCurrency(Currency.USD);
        request.setBranchID(1);

        ownedAccount = new AccountResponseDTO();
        ownedAccount.setAccountID(accountId);
        ownedAccount.setClientID(CLIENT_ID);
        ownedAccount.setAgentID(AGENT_ID);
        ownedAccount.setAccountType(AccountType.SAVINGS);
        ownedAccount.setAccountStatus(AccountStatus.ACTIVE);
        ownedAccount.setOpeningDate(LocalDate.now());
        ownedAccount.setInitialDeposit(1000.00);
        ownedAccount.setCurrency(Currency.USD);
        ownedAccount.setBranchID(1);

        foreignAccount = new AccountResponseDTO();
        foreignAccount.setAccountID(UUID.randomUUID().toString());
        foreignAccount.setClientID(CLIENT_ID);
        foreignAccount.setAgentID(OTHER_AGENT_ID); // different agent
    }

    // =========================================================================
    // createAccount
    // =========================================================================

    @Nested
    class CreateAccount {

        @Test
        void agent_createsAccount_returnsDTO() {
            when(accountRepository.createAccount(
                    CLIENT_ID, AccountType.SAVINGS, AccountStatus.ACTIVE,
                    1000.00, Currency.USD, 1, AGENT_ID))
                    .thenReturn(ownedAccount);

            AccountResponseDTO result = accountService.createAccount(request, agentActor());

            assertNotNull(result);
            assertEquals(accountId, result.getAccountID());
            assertEquals(CLIENT_ID, result.getClientID());
            assertEquals(AGENT_ID, result.getAgentID());
            verify(accountRepository).createAccount(
                    CLIENT_ID, AccountType.SAVINGS, AccountStatus.ACTIVE,
                    1000.00, Currency.USD, 1, AGENT_ID);
        }

        @Test
        void agent_createsAccount_publishesAuditLog() {
            when(accountRepository.createAccount(any(), any(), any(), anyDouble(), any(), anyInt(), any()))
                    .thenReturn(ownedAccount);

            accountService.createAccount(request, agentActor());

            verify(logPublisher).publish(argThat(msg ->
                    "CREATE".equals(msg.crudType())
                    && CLIENT_ID.equals(msg.clientId())
                    && AGENT_ID.equals(msg.agentId())));
        }

        @Test
        void admin_createAccount_throwsForbidden() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> accountService.createAccount(request, adminActor()));

            assertEquals("Only agents may perform this operation", ex.getMessage());
            verifyNoInteractions(accountRepository);
            verifyNoInteractions(logPublisher);
        }
    }

    // =========================================================================
    // getAccountByClientID
    // =========================================================================

    @Nested
    class GetAccountByClientID {

        @Test
        void agent_returnsOwnAccountsForClient() {
            when(accountRepository.getAccountByClientIDAndAgentID(CLIENT_ID, AGENT_ID))
                    .thenReturn(List.of(ownedAccount));

            List<AccountResponseDTO> result = accountService.getAccountByClientID(CLIENT_ID, agentActor());

            assertNotNull(result);
            assertEquals(1, result.size());
            assertEquals(AGENT_ID, result.get(0).getAgentID());
            verify(accountRepository).getAccountByClientIDAndAgentID(CLIENT_ID, AGENT_ID);
            verify(accountRepository, never()).getAccountByClientID(any());
        }

        @Test
        void agent_clientHasNoAccountsOwnedByAgent_returnsEmptyList() {
            when(accountRepository.getAccountByClientIDAndAgentID(CLIENT_ID, AGENT_ID))
                    .thenReturn(Collections.emptyList());

            List<AccountResponseDTO> result = accountService.getAccountByClientID(CLIENT_ID, agentActor());

            assertNotNull(result);
            assertTrue(result.isEmpty());
        }

        @Test
        void admin_getAccountByClientID_throwsForbidden() {
            assertThrows(ForbiddenException.class,
                    () -> accountService.getAccountByClientID(CLIENT_ID, adminActor()));
            verifyNoInteractions(accountRepository);
        }
    }

    // =========================================================================
    // getAllAccounts
    // =========================================================================

    @Nested
    class GetAllAccounts {

        @Test
        void agent_returnsAllAccountsCreatedByAgent() {
            when(accountRepository.getAccountsByAgentID(AGENT_ID))
                    .thenReturn(List.of(ownedAccount));

            List<AccountResponseDTO> result = accountService.getAllAccounts(agentActor());

            assertNotNull(result);
            assertEquals(1, result.size());
            verify(accountRepository).getAccountsByAgentID(AGENT_ID);
            verify(accountRepository, never()).getAllAccounts();
        }

        @Test
        void agent_noAccounts_returnsEmptyList() {
            when(accountRepository.getAccountsByAgentID(AGENT_ID))
                    .thenReturn(Collections.emptyList());

            List<AccountResponseDTO> result = accountService.getAllAccounts(agentActor());

            assertTrue(result.isEmpty());
        }

        @Test
        void admin_getAllAccounts_throwsForbidden() {
            assertThrows(ForbiddenException.class,
                    () -> accountService.getAllAccounts(adminActor()));
            verifyNoInteractions(accountRepository);
        }
    }

    // =========================================================================
    // deleteAccount
    // =========================================================================

    @Nested
    class DeleteAccount {

        @Test
        void agent_ownsAccount_deletesAndReturnsDTO() {
            when(accountRepository.getAccountByAccountID(accountId)).thenReturn(ownedAccount);
            when(accountRepository.deleteAccount(accountId)).thenReturn(ownedAccount);

            AccountResponseDTO result = accountService.deleteAccount(accountId, agentActor());

            assertNotNull(result);
            assertEquals(accountId, result.getAccountID());
            verify(accountRepository).getAccountByAccountID(accountId);
            verify(accountRepository).deleteAccount(accountId);
        }

        @Test
        void agent_ownsAccount_publishesAuditLog() {
            when(accountRepository.getAccountByAccountID(accountId)).thenReturn(ownedAccount);
            when(accountRepository.deleteAccount(accountId)).thenReturn(ownedAccount);

            accountService.deleteAccount(accountId, agentActor());

            verify(logPublisher).publish(argThat(msg ->
                    "DELETE".equals(msg.crudType())
                    && CLIENT_ID.equals(msg.clientId())
                    && AGENT_ID.equals(msg.agentId())));
        }

        @Test
        void agent_doesNotOwnAccount_throwsNotFound() {
            // foreignAccount.agentID != AGENT_ID — returns 404 to prevent existence leaking
            when(accountRepository.getAccountByAccountID(accountId)).thenReturn(foreignAccount);

            assertThrows(NotFoundException.class,
                    () -> accountService.deleteAccount(accountId, agentActor()));

            verify(accountRepository, never()).deleteAccount(any());
            verifyNoInteractions(logPublisher);
        }

        @Test
        void agent_accountNotFound_throwsNotFound() {
            // Repository returns a DTO with null accountID when the item is absent
            AccountResponseDTO empty = new AccountResponseDTO();
            when(accountRepository.getAccountByAccountID(accountId)).thenReturn(empty);

            assertThrows(NotFoundException.class,
                    () -> accountService.deleteAccount(accountId, agentActor()));

            verify(accountRepository, never()).deleteAccount(any());
        }

        @Test
        void admin_deleteAccount_throwsForbidden() {
            assertThrows(ForbiddenException.class,
                    () -> accountService.deleteAccount(accountId, adminActor()));
            verifyNoInteractions(accountRepository);
        }
    }

    // =========================================================================
    // deleteAllByClientID  (GDPR cascade — deletes all accounts for a client
    //                       regardless of which agent created them)
    // =========================================================================

    @Nested
    class DeleteAllByClientID {

        @Test
        void agent_deletesAllAccountsForClient() {
            when(accountRepository.deleteAllByClientID(CLIENT_ID)).thenReturn(3);

            int deleted = accountService.deleteAllByClientID(CLIENT_ID, agentActor());

            assertEquals(3, deleted);
            verify(accountRepository).deleteAllByClientID(CLIENT_ID);
        }

        @Test
        void agent_noAccountsForClient_returnsZero() {
            when(accountRepository.deleteAllByClientID(CLIENT_ID)).thenReturn(0);

            int deleted = accountService.deleteAllByClientID(CLIENT_ID, agentActor());

            assertEquals(0, deleted);
        }

        @Test
        void admin_deleteAllByClientID_throwsForbidden() {
            assertThrows(ForbiddenException.class,
                    () -> accountService.deleteAllByClientID(CLIENT_ID, adminActor()));
            verifyNoInteractions(accountRepository);
        }
    }
}
