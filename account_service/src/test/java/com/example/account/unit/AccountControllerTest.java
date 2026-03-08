package com.example.account.unit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.example.account.controller.AccountController;
import com.example.account.dto.AccountResponseDTO;
import com.example.account.enums.AccountStatus;
import com.example.account.enums.AccountType;
import com.example.account.service.AccountService;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.example.account.enums.Currency;
import com.example.account.exception.GlobalExceptionHandler;
import com.example.account.exception.NotFoundException;

import java.util.UUID;

public class AccountControllerTest {
    private MockMvc mockMvc;

    @Mock
    private AccountService accountService;

    @InjectMocks
    private AccountController accountController;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        mockMvc = MockMvcBuilders.standaloneSetup(accountController)
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();
    }

    @Test
    void createAccount_ShouldReturnOk() throws Exception {
        // Account Details
        String accountID = UUID.randomUUID().toString();
        String clientID = "CLT-001";
        AccountType accountType = AccountType.SAVINGS;
        AccountStatus accountStatus = AccountStatus.ACTIVE;
        double intialDeposit = 1000.00;
        Currency currency = Currency.USD;
        int branchID = 1;

        AccountResponseDTO dto = new AccountResponseDTO();
        dto.setAccountID(accountID);
        dto.setClientID(clientID);
        dto.setAccountType(accountType);
        dto.setAccountStatus(accountStatus);
        dto.setInitialDeposit(intialDeposit);
        dto.setCurrency(currency);
        dto.setBranchID(branchID);

        String requestBody = """
        {
            "clientID": "CLT-001",
            "accountType": "SAVINGS",
            "initialDeposit": 1000.00,
            "currency": "USD",
            "branchID": 1
        }
        """;

        when(accountService.createAccount(any())).thenReturn(dto);

        mockMvc.perform(post("/api/accounts")
            .contentType(MediaType.APPLICATION_JSON)
            .content(requestBody))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accountID").value(accountID))
            .andExpect(jsonPath("$.clientID").value(clientID))
            .andExpect(jsonPath("$.accountType").value("SAVINGS"))
            .andExpect(jsonPath("$.accountStatus").value("ACTIVE"))
            .andExpect(jsonPath("$.initialDeposit").value(1000.00))
            .andExpect(jsonPath("$.currency").value("USD"))
            .andExpect(jsonPath("$.branchID").value(1));

        verify(accountService, times(1)).createAccount(any());
    }

    @Test
    void createAccount_malformedRequest_ShouldReturnBadRequest() throws Exception {
        // missing branchID
        String requestBody = """
        {
            "clientID": "CLT-001",
            "accountType": "SAVINGS",
            "initialDeposit": 1000.00,
            "currency": "USD", 
        }
        """;

        mockMvc.perform(post("/api/accounts")
            .contentType(MediaType.APPLICATION_JSON)
            .content(requestBody))
            .andExpect(status().isBadRequest());

        verify(accountService, times(0)).createAccount(any());
    }

    @Test
    void deleteAccount_ShouldReturnOk() throws Exception {
        String accountID = UUID.randomUUID().toString();
        String clientID = "CLT-001";
        AccountType accountType = AccountType.SAVINGS;
        AccountStatus accountStatus = AccountStatus.ACTIVE;
        double intialDeposit = 1000.00;
        Currency currency = Currency.USD;
        int branchID = 1;

        AccountResponseDTO deletedAccount = new AccountResponseDTO();
        deletedAccount.setAccountID(accountID);
        deletedAccount.setClientID(clientID);
        deletedAccount.setAccountType(accountType);
        deletedAccount.setAccountStatus(accountStatus);
        deletedAccount.setInitialDeposit(intialDeposit);
        deletedAccount.setCurrency(currency);
        deletedAccount.setBranchID(branchID);

        when(accountService.deleteAccount(eq(accountID))).thenReturn(deletedAccount);
        

        mockMvc.perform(delete("/api/accounts/{accountID}", accountID))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accountID").value(accountID))
            .andExpect(jsonPath("$.clientID").value(clientID))
            .andExpect(jsonPath("$.accountType").value(accountType.toString()))
            .andExpect(jsonPath("$.accountStatus").value(accountStatus.toString()))
            .andExpect(jsonPath("$.initialDeposit").value(1000.00))
            .andExpect(jsonPath("$.currency").value(currency.toString()))
            .andExpect(jsonPath("$.branchID").value(branchID));
;

        verify(accountService, times(1)).deleteAccount(eq(accountID));
    }

    @Test
    void deleteAccount_NotFound_ShouldReturnNotFound() throws Exception {
        String accountID = UUID.randomUUID().toString();

        when(accountService.deleteAccount(eq(accountID))).thenThrow(NotFoundException.class);

        mockMvc.perform(delete("/api/accounts/{accountID}", accountID))
            .andExpect(status().isNotFound());

        verify(accountService, times(1)).deleteAccount(eq(accountID));
    }

}
