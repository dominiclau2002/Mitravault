package com.example.account.service;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.example.account.dto.AccountRequestDTO;
import com.example.account.dto.AccountResponseDTO;
import com.example.account.repository.AccountRepository;

// to do: incorporate logging logic
@Service
public class AccountService {
    private AccountRepository accountRepository;

    @Autowired
    public AccountService(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    public AccountResponseDTO createAccount(AccountRequestDTO request) {
        return accountRepository.createAccount(
            request.getClientID(), 
            request.getAccountType(), 
            request.getAccountStatus(),
            request.getInitialDeposit(),
            request.getCurrency(),
            request.getBranchID());
    }

    public List<AccountResponseDTO> getAccountByClientID(String clientID) {
        return accountRepository.getAccountByClientID(clientID);
    }

    public List<AccountResponseDTO> getAllAccounts() {
        return accountRepository.getAllAccounts();
    }

    public AccountResponseDTO deleteAccount(String accountID) {
        AccountResponseDTO deletedAccount = accountRepository.deleteAccount(accountID);
        return deletedAccount;
    }
        
}
