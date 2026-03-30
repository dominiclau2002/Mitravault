package com.example.account.unit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.example.account.dto.AccountRequestDTO;
import com.example.account.dto.AccountResponseDTO;
import com.example.account.enums.AccountStatus;
import com.example.account.enums.AccountType;
import com.example.account.enums.Currency;
import com.example.account.repository.AccountRepository;
import com.example.account.service.AccountService;
import com.example.account.service.LogPublisher;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccountServiceTest {

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private LogPublisher logPublisher;

    @InjectMocks
    private AccountService accountService;

    private AccountRequestDTO mockRequest;
    private AccountResponseDTO mockResponse;
    private UUID mockUUID;

    @BeforeEach
    void setUp() {
        mockRequest = new AccountRequestDTO();
        mockRequest.setClientID("client-123");
        mockRequest.setAccountType(AccountType.SAVINGS);
        mockRequest.setAccountStatus(AccountStatus.ACTIVE);
        mockRequest.setInitialDeposit(1000.00);
        mockRequest.setCurrency(Currency.USD);
        mockRequest.setBranchID(1);

        mockUUID = UUID.randomUUID();

        mockResponse = new AccountResponseDTO();
        mockResponse.setAccountID(mockUUID.toString());
        mockResponse.setClientID("client-123");
        mockResponse.setAgentID("agent-001");
        mockResponse.setAccountType(AccountType.SAVINGS);
        mockResponse.setAccountStatus(AccountStatus.ACTIVE);
        mockResponse.setOpeningDate(LocalDate.now());
        mockResponse.setInitialDeposit(1000.00);
        mockResponse.setCurrency(Currency.USD);
        mockResponse.setBranchID(1);
    }

    // --- createAccount ---

    @Test
    void testCreateAccount_ReturnsCreatedAccount() {
        when(accountRepository.createAccount(
            mockRequest.getClientID(),
            mockRequest.getAccountType(),
            mockRequest.getAccountStatus(),
            mockRequest.getInitialDeposit(),
            mockRequest.getCurrency(),
            mockRequest.getBranchID(),
            "agent-001"
        )).thenReturn(mockResponse);

        AccountResponseDTO result = accountService.createAccount(mockRequest, "agent-001");

        assertNotNull(result);
        assertEquals(mockUUID.toString(), result.getAccountID());
        assertEquals("client-123", result.getClientID());
        assertEquals("agent-001", result.getAgentID());
        assertEquals(AccountType.SAVINGS, result.getAccountType());
        assertEquals(AccountStatus.ACTIVE, result.getAccountStatus());
        assertEquals(1000.00, result.getInitialDeposit());
        assertEquals(Currency.USD, result.getCurrency());
        assertEquals(1, result.getBranchID());

        verify(accountRepository, times(1)).createAccount(
            mockRequest.getClientID(),
            mockRequest.getAccountType(),
            mockRequest.getAccountStatus(),
            mockRequest.getInitialDeposit(),
            mockRequest.getCurrency(),
            mockRequest.getBranchID(),
            "agent-001"
        );
        verify(logPublisher, times(1)).publish(any());
    }

    @Test
    void testCreateAccount_PublishesAuditLog() {
        when(accountRepository.createAccount(any(), any(), any(), anyDouble(), any(), anyInt(), any()))
            .thenReturn(mockResponse);

        accountService.createAccount(mockRequest, "agent-001");

        verify(logPublisher, times(1)).publish(argThat(msg ->
            "CREATE".equals(msg.crudType())
            && "client-123".equals(msg.clientId())
            && "agent-001".equals(msg.agentId())
        ));
    }

    // --- getAccountByClientID ---

    @Test
    void testGetAccountByClientID_ReturnsList() {
        when(accountRepository.getAccountByClientID("client-123"))
            .thenReturn(List.of(mockResponse));

        List<AccountResponseDTO> result = accountService.getAccountByClientID("client-123");

        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals(mockUUID.toString(), result.get(0).getAccountID());
        assertEquals("client-123", result.get(0).getClientID());

        verify(accountRepository, times(1)).getAccountByClientID("client-123");
    }

    @Test
    void testGetAccountByClientID_NoAccounts_ReturnsEmptyList() {
        when(accountRepository.getAccountByClientID("client-999"))
            .thenReturn(Collections.emptyList());

        List<AccountResponseDTO> result = accountService.getAccountByClientID("client-999");

        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @Test
    void testGetAccountByClientID_MultipleAccounts_ReturnsAll() {
        AccountResponseDTO secondAccount = new AccountResponseDTO();
        secondAccount.setAccountID(mockUUID.toString());
        secondAccount.setClientID("client-123");
        secondAccount.setAccountType(AccountType.CHECKING);

        when(accountRepository.getAccountByClientID("client-123"))
            .thenReturn(List.of(mockResponse, secondAccount));

        List<AccountResponseDTO> result = accountService.getAccountByClientID("client-123");

        assertEquals(2, result.size());
    }

    // --- getAllAccounts ---

    @Test
    void testGetAllAccounts_ReturnsList() {
        when(accountRepository.getAllAccounts()).thenReturn(List.of(mockResponse));

        List<AccountResponseDTO> result = accountService.getAllAccounts();

        assertNotNull(result);
        assertEquals(1, result.size());
        verify(accountRepository, times(1)).getAllAccounts();
    }

    @Test
    void testGetAllAccounts_NoAccounts_ReturnsEmptyList() {
        when(accountRepository.getAllAccounts()).thenReturn(Collections.emptyList());

        List<AccountResponseDTO> result = accountService.getAllAccounts();

        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    // --- deleteAccount ---

    @Test
    void testDeleteAccount_ReturnsDeletedAccount() {
        when(accountRepository.deleteAccount(mockUUID.toString())).thenReturn(mockResponse);

        AccountResponseDTO result = accountService.deleteAccount(mockUUID.toString(), "agent-001");

        assertNotNull(result);
        assertEquals(mockUUID.toString(), result.getAccountID());
        assertEquals("client-123", result.getClientID());
        verify(accountRepository, times(1)).deleteAccount(mockUUID.toString());
        verify(logPublisher, times(1)).publish(any());
    }

    @Test
    void testDeleteAccount_PublishesAuditLog() {
        when(accountRepository.deleteAccount(mockUUID.toString())).thenReturn(mockResponse);

        accountService.deleteAccount(mockUUID.toString(), "agent-001");

        verify(logPublisher, times(1)).publish(argThat(msg ->
            "DELETE".equals(msg.crudType())
            && "client-123".equals(msg.clientId())
            && "agent-001".equals(msg.agentId())
        ));
    }
}
